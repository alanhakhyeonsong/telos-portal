package io.telos.portal.web

import io.telos.portal.common.web.TraceIds
import jakarta.servlet.FilterChain
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.slf4j.MDC
import org.springframework.core.Ordered
import org.springframework.core.annotation.Order
import org.springframework.stereotype.Component
import org.springframework.web.filter.OncePerRequestFilter

/**
 * 요청마다 추적 ID 를 만들어 MDC(로그)와 응답 헤더 X-Trace-Id 에 둔다 (CLAUDE.md §5-1).
 * 보안 필터보다 먼저 돌아 401·403 응답과 그 로그에도 같은 값이 붙는다. 컨테이너 오류 디스패치(/error)에서도 돌고,
 * 그때는 첫 디스패치에서 만든 값을 요청 속성에서 다시 쓴다.
 * 들어오는 헤더 값은 쓰지 않는다(로그 위조 방지). OpenTelemetry·Micrometer Tracing 을 도입하면 그쪽이 같은 MDC 키(traceId)를
 * 쓰므로 이 필터를 지우고 그 trace-id 를 헤더·본문에 싣는다(ADR 0023)
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
class TraceIdFilter : OncePerRequestFilter() {
    override fun shouldNotFilterErrorDispatch() = false

    override fun doFilterInternal(
        request: HttpServletRequest,
        response: HttpServletResponse,
        chain: FilterChain,
    ) {
        val id = (request.getAttribute(ATTRIBUTE) as? String) ?: TraceIds.newId().also { request.setAttribute(ATTRIBUTE, it) }
        MDC.put(TraceIds.MDC_KEY, id)
        response.setHeader(TraceIds.HEADER, id)
        try {
            chain.doFilter(request, response)
        } finally {
            MDC.remove(TraceIds.MDC_KEY)
        }
    }

    private companion object {
        val ATTRIBUTE = TraceIdFilter::class.java.name + ".traceId"
    }
}
