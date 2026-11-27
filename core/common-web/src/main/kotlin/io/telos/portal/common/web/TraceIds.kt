package io.telos.portal.common.web

import org.slf4j.MDC
import java.util.UUID

/**
 * 요청 추적 ID. 실행 모듈의 필터가 요청마다 정해 MDC 와 응답 헤더에 둔다.
 * 형식은 W3C trace-id 와 같은 소문자 16진수 32자다. 추적이 켜진 실행에서는 서버 스팬의 OpenTelemetry 트레이스 ID 이고(ADR 0023 갱신),
 * 꺼진 실행에서는 newId() 로 만든 값이다
 */
object TraceIds {
    const val MDC_KEY = "traceId"
    const val HEADER = "X-Trace-Id"

    private val FORMAT = Regex("^[0-9a-f]{32}$")
    private const val INVALID = "00000000000000000000000000000000"

    fun current(): String? = MDC.get(MDC_KEY)

    fun newId(): String = UUID.randomUUID().toString().replace("-", "")

    /** W3C trace-id 형식(소문자 16진수 32자, 모두 0 은 무효)인지 */
    fun isValid(id: String): Boolean = FORMAT.matches(id) && id != INVALID
}
