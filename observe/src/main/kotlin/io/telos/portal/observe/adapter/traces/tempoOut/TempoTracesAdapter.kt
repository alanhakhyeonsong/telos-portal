package io.telos.portal.observe.adapter.traces.tempoOut

import io.telos.portal.common.tempo.TempoClient
import io.telos.portal.observe.ObserveQueryEnabled
import io.telos.portal.observe.adapter.common.support.BackendCalls
import io.telos.portal.observe.application.port.outbound.traces.SpanRecord
import io.telos.portal.observe.application.port.outbound.traces.TraceSummaryRecord
import io.telos.portal.observe.application.port.outbound.traces.TracesOutPort
import io.telos.portal.observe.domain.model.TimeRange
import io.telos.portal.observe.domain.model.TraceId
import org.springframework.stereotype.Component

/** Tempo 조회 (검색 /api/search, 트레이스 /api/v2/traces) */
@Component
@ObserveQueryEnabled
class TempoTracesAdapter(
    private val client: TempoClient,
) : TracesOutPort {
    private val calls = BackendCalls()

    override fun search(
        traceql: String,
        range: TimeRange,
        limit: Int,
    ): List<TraceSummaryRecord> =
        calls.call { client.search(traceql, range.requestedFrom, range.requestedTo, limit) }.map {
            TraceSummaryRecord(it.traceId, it.rootServiceName, it.rootTraceName, it.startNanos, it.durationMs)
        }

    override fun trace(id: TraceId): List<SpanRecord>? =
        calls.call { client.trace(id.value) }?.spans?.map {
            SpanRecord(it.spanId, it.parentSpanId, it.name, it.startNanos, it.endNanos, it.error, it.resource, it.attributes)
        }
}
