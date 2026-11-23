package io.telos.portal.authz.adapter.common.web

import io.telos.portal.authz.AuthzPolicyEnabled
import io.telos.portal.authz.application.service.support.PolicyStore
import jakarta.servlet.FilterChain
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.stereotype.Component
import org.springframework.web.filter.OncePerRequestFilter

/** 모든 포털 API 응답에 지금 쓰는 정책 revision 을 싣는다. 화면은 값이 바뀌면 권한을 다시 받는다 (design.md §3.13.5) */
@Component
@AuthzPolicyEnabled
class PolicyRevisionFilter(
    private val store: PolicyStore,
) : OncePerRequestFilter() {
    override fun shouldNotFilter(request: HttpServletRequest) = !request.requestURI.startsWith("/api/")

    override fun doFilterInternal(
        request: HttpServletRequest,
        response: HttpServletResponse,
        chain: FilterChain,
    ) {
        response.setHeader(HEADER, store.current()?.revision ?: NONE)
        chain.doFilter(request, response)
    }

    companion object {
        const val HEADER = "X-Telos-Policy-Revision"
        const val NONE = "none"
    }
}
