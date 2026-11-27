package io.telos.portal.common.loki

/** 로그 한 줄. metadata 는 structuredMetadata 와 parsed 를 합친 값이다 (같은 키는 structuredMetadata 가 이긴다) */
data class LokiEntry(
    val timestampNanos: Long,
    val line: String,
    val stream: Map<String, String>,
    val metadata: Map<String, String>,
)
