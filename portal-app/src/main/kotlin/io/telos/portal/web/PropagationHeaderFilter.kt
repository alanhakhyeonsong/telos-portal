package io.telos.portal.web

import jakarta.servlet.FilterChain
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletRequestWrapper
import jakarta.servlet.http.HttpServletResponse
import org.springframework.core.Ordered
import org.springframework.core.annotation.Order
import org.springframework.stereotype.Component
import org.springframework.web.filter.OncePerRequestFilter
import java.util.Collections
import java.util.Enumeration

/**
 * 들어오는 추적 전파 헤더(W3C traceparent·tracestate·baggage, B3)를 가린다 (ADR 0023 2026-11-27 갱신).
 * 포털의 모든 경로(브라우저 /api, 도구 /hooks)는 트레이스의 시작점이다. 전파 헤더를 받으면 요청한 쪽이 트레이스 ID 를 정하게 되어
 * 오류 본문·로그·감사 기록의 traceId 를 꾸밀 수 있다. 서버 관측 필터(HIGHEST_PRECEDENCE+1)보다 먼저 돌아 그 필터가 헤더를 보지 못하게 한다.
 * Boot 전파 설정(management.tracing.propagation.consume)은 나가는 호출 설정과 얽혀 있어 여기서 끊는다
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
class PropagationHeaderFilter : OncePerRequestFilter() {
    override fun shouldNotFilterErrorDispatch() = false

    override fun doFilterInternal(
        request: HttpServletRequest,
        response: HttpServletResponse,
        chain: FilterChain,
    ) {
        val hasAny = request.headerNames.asSequence().any { isPropagation(it) }
        chain.doFilter(if (hasAny) Hidden(request) else request, response)
    }

    private class Hidden(
        request: HttpServletRequest,
    ) : HttpServletRequestWrapper(request) {
        override fun getHeader(name: String): String? = if (isPropagation(name)) null else super.getHeader(name)

        override fun getHeaders(name: String): Enumeration<String> =
            if (isPropagation(name)) Collections.emptyEnumeration() else super.getHeaders(name)

        override fun getHeaderNames(): Enumeration<String> =
            Collections.enumeration(
                super
                    .getHeaderNames()
                    .asSequence()
                    .filterNot { isPropagation(it) }
                    .toList(),
            )
    }

    companion object {
        private val NAMES = setOf("traceparent", "tracestate", "baggage", "b3")
        private const val B3_PREFIX = "x-b3-"

        fun isPropagation(name: String): Boolean {
            val lower = name.lowercase()
            return lower in NAMES || lower.startsWith(B3_PREFIX)
        }
    }
}
