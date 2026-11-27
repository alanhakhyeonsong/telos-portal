package io.telos.portal.observe.adapter.observe.restIn

import io.telos.portal.authz.AuthzPolicyEnabled
import io.telos.portal.common.web.CursorPage
import io.telos.portal.common.web.Cursors
import io.telos.portal.common.web.InvalidPageRequestException
import io.telos.portal.common.web.PageRequests
import io.telos.portal.observe.ObserveEnabled
import io.telos.portal.observe.application.port.inbound.alert.AlertQueryInPort
import io.telos.portal.observe.application.port.inbound.alert.AppAlertQuery
import io.telos.portal.observe.application.port.inbound.comparison.ComparisonQuery
import io.telos.portal.observe.application.port.inbound.comparison.DeliveryComparisonInPort
import io.telos.portal.observe.application.port.inbound.logs.LogSearchQuery
import io.telos.portal.observe.application.port.inbound.logs.ObserveLogsInPort
import io.telos.portal.observe.application.port.inbound.metrics.MetricQuery
import io.telos.portal.observe.application.port.inbound.metrics.ObserveMetricsInPort
import io.telos.portal.observe.application.port.inbound.traces.ObserveTracesInPort
import io.telos.portal.observe.application.port.inbound.traces.TraceListQuery
import io.telos.portal.observe.domain.exception.InvalidFilterException
import io.telos.portal.observe.domain.exception.ObserveDisabledException
import io.telos.portal.observe.domain.model.CommitSha
import io.telos.portal.observe.domain.model.LogFilter
import io.telos.portal.observe.domain.model.TimeRange
import io.telos.portal.observe.domain.model.TraceId
import org.springframework.beans.factory.ObjectProvider
import org.springframework.format.annotation.DateTimeFormat
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.security.oauth2.core.oidc.user.OidcUser
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import java.time.Clock
import java.time.Duration
import java.time.Instant

/**
 * 앱 상세 > 관측 (계획 portal-observe-mgmt-delivery observe API 설계, design.md §3.13.5). 리소스는 trn:telos:<env>:<team>:app/<app> 이다.
 * 지표·알림·배포 전후 비교는 observe:ReadMetrics(비교는 deploy:Read 도), 로그는 observe:ReadLogs, 트레이스는 observe:ReadTraces.
 * 다른 팀 404, 권한 없음 403. 관측 백엔드 주소가 없으면 503 OBSERVE_DISABLED. 기간은 from·to(기본 최근 1시간, 최대 7일, 30일 안)
 */
@RestController
@RequestMapping("/api/teams/{team}/apps/{app}/environments/{environment}/observe")
@AuthzPolicyEnabled
@ObserveEnabled
class ObserveController(
    private val access: ObserveAccess,
    private val metrics: ObjectProvider<ObserveMetricsInPort>,
    private val comparison: ObjectProvider<DeliveryComparisonInPort>,
    private val logs: ObjectProvider<ObserveLogsInPort>,
    private val traces: ObjectProvider<ObserveTracesInPort>,
    private val alerts: AlertQueryInPort,
    private val clock: Clock = Clock.systemUTC(),
) {
    /** 화면이 그릴 패널 목록. 앱 지표가 없으면 앱 패널은 available=false */
    @GetMapping("/panels")
    fun panels(
        @AuthenticationPrincipal user: OidcUser,
        @PathVariable("team") team: String,
        @PathVariable("app") app: String,
        @PathVariable("environment") environment: String,
    ): PanelListResponse {
        val scope = access.scope(user, team, app, environment, READ_METRICS)
        return PanelListResponse(port(metrics).panels(scope).map(PanelInfoResponse::from))
    }

    /** 패널 하나의 계열. step 은 서버가 정한다(300점 이하) */
    @GetMapping("/metrics/{panel}")
    fun metric(
        @AuthenticationPrincipal user: OidcUser,
        @PathVariable("team") team: String,
        @PathVariable("app") app: String,
        @PathVariable("environment") environment: String,
        @PathVariable("panel") panel: String,
        @RequestParam(name = "from", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) from: Instant?,
        @RequestParam(name = "to", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) to: Instant?,
    ): MetricResponse {
        val scope = access.scope(user, team, app, environment, READ_METRICS)
        return MetricResponse.from(port(metrics).metric(MetricQuery(scope, panel, TimeRange.of(from, to, clock.instant()))))
    }

    /** 배포 기록 하나의 전·후 구간 비교. window 는 10m·30m·60m (기본 30m) */
    @GetMapping("/deliveries/{commitSha}/comparison")
    fun comparison(
        @AuthenticationPrincipal user: OidcUser,
        @PathVariable("team") team: String,
        @PathVariable("app") app: String,
        @PathVariable("environment") environment: String,
        @PathVariable("commitSha") commitSha: String,
        @RequestParam(name = "window", required = false) window: String?,
    ): ComparisonResponse {
        val scope = access.scope(user, team, app, environment, READ_METRICS)
        access.require(user, DEPLOY_READ, scope)
        val w = WINDOWS[window ?: DEFAULT_WINDOW] ?: throw InvalidFilterException("window 는 ${WINDOWS.keys.joinToString()} 중 하나입니다")
        return ComparisonResponse.from(port(comparison).compare(ComparisonQuery(scope, CommitSha(commitSha), w)))
    }

    /** 로그 검색. 최신순, limit 기본 100 최대 500, 줄은 8 KiB 에서 자른다 */
    @Suppress("LongParameterList")
    @GetMapping("/logs")
    fun logs(
        @AuthenticationPrincipal user: OidcUser,
        @PathVariable("team") team: String,
        @PathVariable("app") app: String,
        @PathVariable("environment") environment: String,
        @RequestParam(name = "from", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) from: Instant?,
        @RequestParam(name = "to", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) to: Instant?,
        @RequestParam(name = "pod", required = false) pod: String?,
        @RequestParam(name = "level", required = false) level: String?,
        @RequestParam(name = "q", required = false) q: String?,
        @RequestParam(name = "traceId", required = false) traceId: String?,
        @RequestParam(name = "limit", required = false) limit: Int?,
        @RequestParam(name = "cursor", required = false) cursor: String?,
    ): CursorPage<LogLineResponse> {
        val scope = access.scope(user, team, app, environment, READ_LOGS)
        val size = limit ?: LOG_DEFAULT_LIMIT
        if (size !in 1..LOG_MAX_LIMIT) throw InvalidPageRequestException("limit 은 1 이상 $LOG_MAX_LIMIT 이하여야 합니다")
        val before = cursor?.let { Cursors.decode(it, 1).single().toLongOrNull() ?: throw InvalidPageRequestException(Cursors.INVALID) }
        val query = LogSearchQuery(scope, TimeRange.of(from, to, clock.instant()), LogFilter.of(pod, level, q, traceId), size, before)
        val page = port(logs).search(query)
        return CursorPage(page.lines.map(LogLineResponse::from), page.nextBeforeNanos?.let { Cursors.encode(listOf(it.toString())) })
    }

    /** 트레이스 목록 (최근 것부터 최대 50) */
    @GetMapping("/traces")
    fun traces(
        @AuthenticationPrincipal user: OidcUser,
        @PathVariable("team") team: String,
        @PathVariable("app") app: String,
        @PathVariable("environment") environment: String,
        @RequestParam(name = "from", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) from: Instant?,
        @RequestParam(name = "to", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) to: Instant?,
        @RequestParam(name = "minDurationMs", required = false) minDurationMs: Long?,
        @RequestParam(name = "errorsOnly", required = false) errorsOnly: Boolean?,
        @RequestParam(name = "limit", required = false) limit: Int?,
    ): TraceListResponse {
        val scope = access.scope(user, team, app, environment, READ_TRACES)
        val size = limit ?: TRACE_MAX_LIMIT
        if (size !in 1..TRACE_MAX_LIMIT) throw InvalidPageRequestException("limit 은 1 이상 $TRACE_MAX_LIMIT 이하여야 합니다")
        if (minDurationMs != null && minDurationMs !in 0..MAX_DURATION_MS) throw InvalidFilterException("minDurationMs 범위가 아닙니다")
        val query = TraceListQuery(scope, TimeRange.of(from, to, clock.instant()), minDurationMs, errorsOnly ?: false, size)
        return TraceListResponse(port(traces).list(query).map(TraceSummaryResponse::from))
    }

    /** 트레이스 하나. 범위 밖 스팬은 개수만, 범위 안 스팬이 없으면 404 TRACE_NOT_FOUND */
    @GetMapping("/traces/{traceId}")
    fun trace(
        @AuthenticationPrincipal user: OidcUser,
        @PathVariable("team") team: String,
        @PathVariable("app") app: String,
        @PathVariable("environment") environment: String,
        @PathVariable("traceId") traceId: String,
    ): TraceResponse {
        val scope = access.scope(user, team, app, environment, READ_TRACES)
        return TraceResponse.from(port(traces).detail(scope, TraceId(traceId)))
    }

    /** 앱 알림 (최신 startsAt 순, 커서). state 는 FIRING·RESOLVED, from·to 는 그 구간에 울리고 있던 알림 */
    @Suppress("LongParameterList")
    @GetMapping("/alerts")
    fun alerts(
        @AuthenticationPrincipal user: OidcUser,
        @PathVariable("team") team: String,
        @PathVariable("app") app: String,
        @PathVariable("environment") environment: String,
        @RequestParam(name = "state", required = false) state: String?,
        @RequestParam(name = "from", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) from: Instant?,
        @RequestParam(name = "to", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) to: Instant?,
        @RequestParam(name = "limit", required = false) limit: Int?,
        @RequestParam(name = "cursor", required = false) cursor: String?,
    ): CursorPage<AlertResponse> {
        val scope = access.scope(user, team, app, environment, READ_METRICS)
        val page =
            alerts.appAlerts(
                AppAlertQuery(scope, AlertCursors.status(state), from, to, PageRequests.limit(limit), AlertCursors.decode(cursor)),
            )
        return CursorPage(page.items.map(AlertResponse::from), page.next?.let(AlertCursors::encode))
    }

    private fun <T : Any> port(p: ObjectProvider<T>): T = p.ifAvailable ?: throw ObserveDisabledException()

    companion object {
        const val READ_METRICS = "observe:ReadMetrics"
        const val READ_LOGS = "observe:ReadLogs"
        const val READ_TRACES = "observe:ReadTraces"
        const val DEPLOY_READ = "deploy:Read"
        private const val DEFAULT_WINDOW = "30m"
        private val WINDOWS = mapOf("10m" to Duration.ofMinutes(10), "30m" to Duration.ofMinutes(30), "60m" to Duration.ofMinutes(60))
        private const val LOG_DEFAULT_LIMIT = 100
        private const val LOG_MAX_LIMIT = 500
        private const val TRACE_MAX_LIMIT = 50
        private const val MAX_DURATION_MS = 3_600_000L
    }
}
