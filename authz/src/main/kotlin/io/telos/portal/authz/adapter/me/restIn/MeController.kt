package io.telos.portal.authz.adapter.me.restIn

import io.telos.portal.authz.application.port.inbound.me.IdentityClaims
import io.telos.portal.authz.application.port.inbound.me.ResolvePrincipalInPort
import io.telos.portal.authz.domain.exception.InvalidIdentityException
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.security.oauth2.core.oidc.user.OidcUser
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

/** 로그인한 사용자 (BFF 세션). 인증이 없으면 보안 설정이 401 을 돌려주고 여기까지 오지 않는다 */
@RestController
@RequestMapping("/api")
class MeController(
    private val principals: ResolvePrincipalInPort,
) {
    @GetMapping("/me")
    fun me(
        @AuthenticationPrincipal user: OidcUser,
    ): MeResponse =
        MeResponse.from(
            principals.resolve(
                IdentityClaims(user.subject, user.preferredUsername, user.getClaimAsStringList(GROUPS_CLAIM).orEmpty()),
            ),
        )

    @ExceptionHandler(InvalidIdentityException::class)
    fun invalid(e: InvalidIdentityException) = ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(ErrorResponse(e.code.name, e.message))

    private companion object {
        const val GROUPS_CLAIM = "groups"
    }
}
