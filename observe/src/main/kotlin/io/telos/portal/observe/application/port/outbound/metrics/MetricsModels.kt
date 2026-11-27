package io.telos.portal.observe.application.port.outbound.metrics

/** 시계열 점. 값이 없거나 수가 아니면(NaN) null */
data class MetricPoint(
    val epochSecond: Long,
    val value: Double?,
)

data class MetricSeries(
    val labels: Map<String, String>,
    val points: List<MetricPoint>,
)

data class MetricSample(
    val labels: Map<String, String>,
    val value: Double?,
)
