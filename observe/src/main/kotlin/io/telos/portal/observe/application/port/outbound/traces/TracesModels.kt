package io.telos.portal.observe.application.port.outbound.traces

data class TraceSummaryRecord(
    val traceId: String,
    val rootService: String?,
    val rootName: String?,
    val startNanos: Long,
    val durationMs: Long?,
)

/** 스팬 하나. resource 는 cluster·namespace·service.name 등, attributes 는 스팬 속성(문자열로) */
data class SpanRecord(
    val spanId: String,
    val parentSpanId: String?,
    val name: String,
    val startNanos: Long,
    val endNanos: Long,
    val error: Boolean,
    val resource: Map<String, String>,
    val attributes: Map<String, String>,
)
