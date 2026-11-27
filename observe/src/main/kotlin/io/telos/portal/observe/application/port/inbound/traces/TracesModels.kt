package io.telos.portal.observe.application.port.inbound.traces

import io.telos.portal.observe.domain.model.ObserveScope
import io.telos.portal.observe.domain.model.TimeRange

data class TraceListQuery(
    val scope: ObserveScope,
    val range: TimeRange,
    val minDurationMs: Long?,
    val errorsOnly: Boolean,
    /** 1~50 */
    val limit: Int,
)

data class TraceSummary(
    val traceId: String,
    val rootName: String?,
    val startNanos: Long,
    val durationMs: Long?,
)

/** 범위 밖 스팬은 이름·속성 없이 hiddenSpans 개수로만 알린다 */
data class TraceDetail(
    val traceId: String,
    val spans: List<VisibleSpan>,
    val hiddenSpans: Int,
)

data class VisibleSpan(
    val spanId: String,
    val parentSpanId: String?,
    val name: String,
    val service: String?,
    val startNanos: Long,
    val endNanos: Long,
    val error: Boolean,
    /** 허용 목록 속성만 */
    val attributes: Map<String, String>,
)
