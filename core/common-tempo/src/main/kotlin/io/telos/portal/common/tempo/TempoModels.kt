package io.telos.portal.common.tempo

/** 검색 결과의 트레이스 요약. traceId 는 소문자 32자리 16진수다 */
data class TempoTraceSummary(
    val traceId: String,
    val rootServiceName: String?,
    val rootTraceName: String?,
    val startNanos: Long,
    /** Tempo 가 주지 않으면 null (1ms 미만 트레이스는 응답에서 빠진다) */
    val durationMs: Long?,
)

data class TempoTrace(
    val spans: List<TempoSpan>,
)

/** 스팬 하나. id 는 소문자 16진수, 속성 값은 모두 문자열로 표현한다 */
data class TempoSpan(
    val traceId: String,
    val spanId: String,
    val parentSpanId: String?,
    val name: String,
    val kind: String?,
    val startNanos: Long,
    val endNanos: Long,
    /** 상태 코드가 STATUS_CODE_ERROR 이면 true */
    val error: Boolean,
    val resource: Map<String, String>,
    val attributes: Map<String, String>,
)
