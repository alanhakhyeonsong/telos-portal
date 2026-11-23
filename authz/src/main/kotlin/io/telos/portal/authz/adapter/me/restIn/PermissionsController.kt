package io.telos.portal.authz.adapter.me.restIn

import io.telos.portal.authz.AuthzPolicyEnabled
import io.telos.portal.authz.application.port.inbound.me.IdentityClaims
import io.telos.portal.authz.application.port.inbound.me.ResolvePrincipalInPort
import io.telos.portal.authz.application.port.inbound.permissions.PermissionsInPort
import io.telos.portal.authz.domain.exception.InvalidResourceException
import org.springframework.http.ResponseEntity
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.security.oauth2.core.oidc.user.OidcUser
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

/** 화면 계산용 권한 (design.md §3.13.5). 리소스를 빼면 메뉴용 제품 요약만 준다 */
@RestController
@RequestMapping("/api/me")
@AuthzPolicyEnabled
class PermissionsController(
    private val principals: ResolvePrincipalInPort,
    private val permissions: PermissionsInPort,
) {
    @GetMapping("/permissions")
    fun permissions(
        @AuthenticationPrincipal user: OidcUser,
        @RequestParam(name = "resource", required = false) resources: List<String>?,
    ): PermissionsResponse {
        val p = principals.resolve(IdentityClaims(user.subject, user.preferredUsername, user.getClaimAsStringList("groups").orEmpty()))
        return PermissionsResponse.from(p, permissions.permissions(p, resources.orEmpty()))
    }

    @ExceptionHandler(InvalidResourceException::class)
    fun invalid(e: InvalidResourceException) = ResponseEntity.badRequest().body(ErrorResponse(e.code.name, e.message))
}
