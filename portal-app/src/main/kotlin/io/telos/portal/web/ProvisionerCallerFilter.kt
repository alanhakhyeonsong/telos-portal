package io.telos.portal.web

import io.fabric8.kubernetes.client.KubernetesClientException
import io.telos.portal.common.kubernetes.TokenReviewer
import jakarta.servlet.FilterChain
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.slf4j.LoggerFactory
import org.springframework.http.HttpStatus
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken
import org.springframework.security.core.authority.SimpleGrantedAuthority
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.web.filter.OncePerRequestFilter

/**
 * 클러스터 안 프로비저너의 내부 API(/internal/provisioner) 호출자 확인 (계획 provisioner-in-cluster PI-D4).
 * Authorization: Bearer 의 SA 토큰을 TokenReview(audience telos-provisioner)로 확인하고, 주체가 허용 목록(portal-api SA)일 때만
 * 권한 PROVISIONER_CALLER 를 준다. 토큰이 없거나 다른 주체면 인증 없이 넘겨 보안 체인이 401 UNAUTHENTICATED 로 답한다.
 * API 서버에 TokenReview 를 묻지 못하면 503 PROVISIONER_UNAVAILABLE 이다(BFF 는 같은 코드로 사용자에게 전한다). 토큰 값은 로그에 남기지 않는다
 */
class ProvisionerCallerFilter(
    private val reviewer: TokenReviewer,
    private val audience: String,
    private val allowedSubjects: Set<String>,
    private val problems: ProblemWriter,
) : OncePerRequestFilter() {
    override fun doFilterInternal(
        request: HttpServletRequest,
        response: HttpServletResponse,
        chain: FilterChain,
    ) {
        val token =
            request
                .getHeader(AUTHORIZATION)
                ?.takeIf { it.startsWith(BEARER) }
                ?.removePrefix(BEARER)
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
        if (token != null) {
            val subject =
                try {
                    reviewer.authenticatedUser(token, audience)
                } catch (e: KubernetesClientException) {
                    log.warn("내부 API 호출자 확인 실패 status={}", e.code)
                    problems.write(request, response, HttpStatus.SERVICE_UNAVAILABLE, UNAVAILABLE, UNAVAILABLE_DETAIL)
                    return
                }
            if (subject != null && subject in allowedSubjects) {
                SecurityContextHolder.getContext().authentication =
                    UsernamePasswordAuthenticationToken.authenticated(subject, null, listOf(SimpleGrantedAuthority(AUTHORITY)))
            } else {
                // 다른 SA·다른 audience·무효 토큰. 주체 이름은 남긴다(토큰이 아니다)
                log.warn("내부 API 호출자 거부 subject={} path={}", subject ?: "-", request.requestURI)
            }
        }
        chain.doFilter(request, response)
    }

    companion object {
        const val AUTHORITY = "PROVISIONER_CALLER"
        private const val AUTHORIZATION = "Authorization"
        private const val BEARER = "Bearer "
        private const val UNAVAILABLE = "PROVISIONER_UNAVAILABLE"
        private const val UNAVAILABLE_DETAIL = "호출자를 확인하지 못해 요청을 처리할 수 없습니다. 잠시 뒤 다시 시도하세요"
        private val log = LoggerFactory.getLogger(ProvisionerCallerFilter::class.java)
    }
}
