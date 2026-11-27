package io.telos.portal.observe.application.port.outbound.logs

/**
 * 로그 한 줄. message 는 JSON 로그면 message 필드, 아니면 줄 그대로다(나가는 어댑터가 정한다).
 * labels 는 스트림 라벨과 structured metadata 를 합친 것(pod, container, trace_id, detected_level 등)
 */
data class LogRecord(
    val timestampNanos: Long,
    val message: String,
    val labels: Map<String, String>,
)
