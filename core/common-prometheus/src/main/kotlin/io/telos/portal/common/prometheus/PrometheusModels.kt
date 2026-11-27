package io.telos.portal.common.prometheus

/** 범위 질의 결과의 시계열 하나 */
data class PromSeries(
    val labels: Map<String, String>,
    val points: List<PromPoint>,
)

/** 시계열의 한 점. NaN, +Inf, -Inf 처럼 유한하지 않거나 읽을 수 없는 값은 null 이다 */
data class PromPoint(
    val epochSecond: Long,
    val value: Double?,
)

/** 즉시 질의 결과의 표본 하나 */
data class PromSample(
    val labels: Map<String, String>,
    val value: Double?,
)
