package io.telos.portal.web

import io.micrometer.tracing.Tracer
import io.telos.portal.common.web.TraceIds
import jakarta.servlet.FilterChain
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.slf4j.MDC
import org.springframework.beans.factory.ObjectProvider
import org.springframework.core.Ordered
import org.springframework.core.annotation.Order
import org.springframework.stereotype.Component
import org.springframework.web.filter.OncePerRequestFilter

/**
 * 요청 추적 ID 를 MDC(로그)와 응답 헤더 X-Trace-Id 에 둔다 (CLAUDE.md §5-1, ADR 0023 2026-11-27 갱신).
 * 값은 서버 관측 필터(ServerHttpObservationFilter, HIGHEST_PRECEDENCE+1)가 연 서버 스팬의 OpenTelemetry 트레이스 ID 다.
 * 추적이 꺼진 실행(local, 시험)이라 현재 스팬이 없으면 지금까지처럼 서버가 새 값을 만든다. 형식은 어느 쪽이든 소문자 16진수 32자다.
 * 관측 필터 뒤·보안 필터 앞에서 돌아 401·403 응답과 그 로그에도 같은 값이 붙는다. 컨테이너 오류 디스패치(/error)에서는
 * 서버 스팬 범위가 이미 닫혔으므로 첫 디스패치에서 정한 값을 요청 속성에서 다시 쓴다.
 * 들어오는 전파 헤더는 PropagationHeaderFilter 가 먼저 가린다(사용자가 트레이스 ID 를 정하지 못하게, 로그 위조 방지)
 */
@Component
@Order(TraceIdFilter.ORDER)
class TraceIdFilter(
    private val tracer: ObjectProvider<Tracer>,
) : OncePerRequestFilter() {
    override fun shouldNotFilterErrorDispatch() = false

    override fun doFilterInternal(
        request: HttpServletRequest,
        response: HttpServletResponse,
        chain: FilterChain,
    ) {
        val id =
            (request.getAttribute(ATTRIBUTE) as? String) ?: (spanTraceId() ?: TraceIds.newId()).also { request.setAttribute(ATTRIBUTE, it) }
        // 추적이 켜져 있으면 MDC 는 추적 쪽이 이미 같은 값으로 채운다. 이 필터는 덮어쓰고, 끝나면 앞의 값으로 되돌린다
        val previous = MDC.get(TraceIds.MDC_KEY)
        MDC.put(TraceIds.MDC_KEY, id)
        response.setHeader(TraceIds.HEADER, id)
        try {
            chain.doFilter(request, response)
        } finally {
            if (previous == null) MDC.remove(TraceIds.MDC_KEY) else MDC.put(TraceIds.MDC_KEY, previous)
        }
    }

    /** 현재 서버 스팬의 트레이스 ID. 추적이 꺼져 있거나(no-op) 값이 W3C 형식이 아니면 null */
    private fun spanTraceId(): String? =
        tracer
            .getIfAvailable()
            ?.currentSpan()
            ?.context()
            ?.traceId()
            ?.takeIf { TraceIds.isValid(it) }

    companion object {
        /** 서버 관측 필터(HIGHEST_PRECEDENCE+1) 바로 뒤 */
        const val ORDER = Ordered.HIGHEST_PRECEDENCE + 2
        private val ATTRIBUTE = TraceIdFilter::class.java.name + ".traceId"
    }
}
