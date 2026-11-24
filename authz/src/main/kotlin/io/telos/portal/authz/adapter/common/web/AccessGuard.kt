package io.telos.portal.authz.adapter.common.web

import io.telos.portal.authz.AuthzPolicyEnabled
import io.telos.portal.authz.adapter.me.restIn.toIdentityClaims
import io.telos.portal.authz.application.port.inbound.authorize.AuthorizeInPort
import io.telos.portal.authz.application.port.inbound.authorize.AuthorizeQuery
import io.telos.portal.authz.application.port.inbound.me.ResolvePrincipalInPort
import io.telos.portal.common.web.TraceIds
import org.springframework.security.oauth2.core.oidc.user.OidcUser
import org.springframework.stereotype.Component

/**
 * 포털 API 의 정책 집행 지점(PEP, design.md §3.13.4). 업무 모듈 컨트롤러가 요청 처리 앞에서 부른다.
 * 로그인 신원을 해석하고 판정한 뒤 허용이 아니면 인가 모듈 예외로 끝낸다(다른 팀 404, 권한 없음 403, AuthzExceptionHandler).
 * 감사 기록의 요청 ID 는 응답 헤더 X-Trace-Id 와 같은 추적 ID 다
 */
@Component
@AuthzPolicyEnabled
class AccessGuard(
    private val principals: ResolvePrincipalInPort,
    private val authorize: AuthorizeInPort,
) {
    /** action 은 product:Verb, resource 는 TRN 원문이다. 형식이 틀리면 InvalidResourceException(400) */
    fun require(
        user: OidcUser,
        action: String,
        resource: String,
    ) {
        val principal = principals.resolve(user.toIdentityClaims())
        authorize.require(AuthorizeQuery(principal, action, resource, TraceIds.current() ?: TraceIds.newId()))
    }
}
