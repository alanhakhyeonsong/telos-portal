package io.telos.portal.web

import jakarta.servlet.FilterChain
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken
import org.springframework.security.core.authority.SimpleGrantedAuthority
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.web.filter.OncePerRequestFilter
import java.security.MessageDigest

/**
 * 도구 이벤트 수신(/hooks 아래)의 인증 (5-5 P4). 출처(Jenkins, Argo CD notifications, Alertmanager)마다 따로인 토큰을 Authorization: Bearer 로 받는다.
 * 맞는 출처의 권한 HOOK_<출처> 하나만 준다. 값은 상수 시간으로 비교하고, 설정이 비어 있으면 어떤 토큰도 맞지 않는다.
 * 토큰은 OpenBao kv/platform/portal/webhook/<출처> 에 있다(로컬 개발은 make portal-dev 의 configtree)
 */
class HookTokenFilter(
    tokens: Map<String, String>,
) : OncePerRequestFilter() {
    private val tokens = tokens.filterValues { it.isNotBlank() }.mapValues { (_, v) -> v.toByteArray() }

    override fun shouldNotFilter(request: HttpServletRequest): Boolean = !request.requestURI.startsWith(HOOKS)

    override fun doFilterInternal(
        request: HttpServletRequest,
        response: HttpServletResponse,
        chain: FilterChain,
    ) {
        val presented =
            request
                .getHeader(AUTHORIZATION)
                ?.takeIf { it.startsWith(BEARER) }
                ?.removePrefix(BEARER)
                ?.toByteArray()
        val source = presented?.let { p -> tokens.entries.firstOrNull { MessageDigest.isEqual(it.value, p) }?.key }
        if (source != null) {
            val auth =
                UsernamePasswordAuthenticationToken.authenticated(
                    "hook:$source",
                    null,
                    listOf(SimpleGrantedAuthority(authority(source))),
                )
            SecurityContextHolder.getContext().authentication = auth
        }
        chain.doFilter(request, response)
    }

    companion object {
        const val HOOKS = "/hooks/"
        const val CI_ENGINE = "ci-engine"
        const val GITOPS_CD = "gitops-cd"

        /** Alertmanager 알림 웹훅 (계획 portal-observe-mgmt-delivery B3) */
        const val ALERTING = "alerting"
        private const val AUTHORIZATION = "Authorization"
        private const val BEARER = "Bearer "

        fun authority(source: String) = "HOOK_" + source.uppercase().replace('-', '_')
    }
}
