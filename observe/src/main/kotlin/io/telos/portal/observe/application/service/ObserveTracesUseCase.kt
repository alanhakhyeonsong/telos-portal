package io.telos.portal.observe.application.service

import io.telos.portal.observe.ObserveQueryEnabled
import io.telos.portal.observe.application.port.inbound.traces.ObserveTracesInPort
import io.telos.portal.observe.application.port.inbound.traces.TraceDetail
import io.telos.portal.observe.application.port.inbound.traces.TraceListQuery
import io.telos.portal.observe.application.port.inbound.traces.TraceSummary
import io.telos.portal.observe.application.port.inbound.traces.VisibleSpan
import io.telos.portal.observe.application.port.outbound.traces.TracesOutPort
import io.telos.portal.observe.domain.exception.TraceNotFoundException
import io.telos.portal.observe.domain.model.ObserveScope
import io.telos.portal.observe.domain.model.TraceId
import org.springframework.stereotype.Service

/**
 * 앱 트레이스. 범위는 resource 속성 cluster·namespace(2026-11-27 Tempo 실측, Alloy 가 붙인다)다.
 * 한 트레이스가 다른 팀·도구 스팬을 지날 수 있어 범위 밖 스팬은 개수만 알린다. 속성은 허용 목록만 보인다(URL 질의 문자열·본문 제외)
 */
@Service
@ObserveQueryEnabled
class ObserveTracesUseCase(
    private val traces: TracesOutPort,
) : ObserveTracesInPort {
    override fun list(query: TraceListQuery): List<TraceSummary> {
        val conditions =
            buildList {
                add("resource.cluster=\"${query.scope.environment}\"")
                add("resource.namespace=\"${query.scope.namespace}\"")
                add("resource.service.namespace=\"${query.scope.tenant}\"")
                query.minDurationMs?.let { add("duration >= ${it}ms") }
                if (query.errorsOnly) add("status = error")
            }
        return traces
            .search(conditions.joinToString(" && ", "{", "}"), query.range, query.limit)
            .sortedByDescending { it.startNanos }
            // 루트 스팬이 다른 서비스(다른 팀일 수 있다)에서 시작했으면 이름을 보이지 않는다
            .map {
                TraceSummary(
                    it.traceId,
                    it.rootName.takeIf { _ ->
                        it.rootService == query.scope.app.value
                    },
                    it.startNanos,
                    it.durationMs,
                )
            }
    }

    override fun detail(
        scope: ObserveScope,
        id: TraceId,
    ): TraceDetail {
        val spans = traces.trace(id) ?: throw TraceNotFoundException()
        val (inside, outside) =
            spans.partition { inScope(it.resource, scope) }
        if (inside.isEmpty()) throw TraceNotFoundException()
        val visible =
            inside.sortedBy { it.startNanos }.map { s ->
                VisibleSpan(
                    spanId = s.spanId,
                    parentSpanId = s.parentSpanId,
                    name = s.name,
                    service = s.resource["service.name"],
                    startNanos = s.startNanos,
                    endNanos = s.endNanos,
                    error = s.error,
                    attributes = s.attributes.filterKeys { it in ATTRIBUTES },
                )
            }
        return TraceDetail(id.value, visible, outside.size)
    }

    /** 범위: cluster·namespace(Alloy 가 붙인다)와 service.namespace(= 테넌트, 표준 앱 차트 OTEL_RESOURCE_ATTRIBUTES). ADR 0008 갱신 */
    private fun inScope(
        resource: Map<String, String>,
        scope: ObserveScope,
    ): Boolean =
        resource["cluster"] == scope.environment.value &&
            resource["namespace"] == scope.namespace &&
            resource["service.namespace"] == scope.tenant.value

    private companion object {
        /** 보여도 되는 스팬 속성. URL 전체(http.url, url.full)는 질의 문자열에 비밀값이 들 수 있어 뺀다 */
        val ATTRIBUTES =
            setOf(
                "method",
                "uri",
                "status",
                "outcome",
                "exception",
                "error",
                "http.method",
                "http.route",
                "http.status_code",
                "http.request.method",
                "http.response.status_code",
                "db.system",
                "db.operation",
                "db.operation.name",
                "rpc.service",
                "rpc.method",
                "server.address",
                "server.port",
                "peer.service",
            )
    }
}
