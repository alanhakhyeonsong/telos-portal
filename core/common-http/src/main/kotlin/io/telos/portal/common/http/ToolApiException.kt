package io.telos.portal.common.http

/** 도구 API 실패. 메시지에 본문을 넣지 않는다 */
class ToolApiException(
    val method: String,
    val path: String,
    val status: Int,
) : RuntimeException("$method $path → HTTP $status")
