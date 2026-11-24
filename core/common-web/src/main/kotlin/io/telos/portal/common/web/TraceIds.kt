package io.telos.portal.common.web

import org.slf4j.MDC
import java.util.UUID

/**
 * 요청 추적 ID. 실행 모듈의 필터가 요청마다 만들어 MDC 와 응답 헤더에 둔다.
 * 형식은 W3C trace-id 와 같은 소문자 16진수 32자라, OpenTelemetry 를 도입하면(design.md §6.3) 그 trace-id 로 바꿔 끼운다
 */
object TraceIds {
    const val MDC_KEY = "traceId"
    const val HEADER = "X-Trace-Id"

    fun current(): String? = MDC.get(MDC_KEY)

    fun newId(): String = UUID.randomUUID().toString().replace("-", "")
}
