package io.telos.portal.authz.adapter.me.restIn

import io.telos.portal.authz.adapter.common.web.ResourceNames
import io.telos.portal.authz.application.port.inbound.me.ResolvePrincipalInPort
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.security.oauth2.core.oidc.user.OidcUser
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

/** 로그인한 사용자 (BFF 세션). 인증이 없으면 보안 설정이 401 을 돌려주고 여기까지 오지 않는다 */
@RestController
@RequestMapping("/api")
class MeController(
    private val principals: ResolvePrincipalInPort,
    private val names: ResourceNames,
) {
    @GetMapping("/me")
    fun me(
        @AuthenticationPrincipal user: OidcUser,
    ): MeResponse = MeResponse.from(principals.resolve(user.toIdentityClaims()), names.environments())
}
