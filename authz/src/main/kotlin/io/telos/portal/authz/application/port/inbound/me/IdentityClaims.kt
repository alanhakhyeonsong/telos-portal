package io.telos.portal.authz.application.port.inbound.me

/** 들어오는 어댑터가 로그인 세션에서 꺼낸 신원 클레임 (Keycloak OIDC: sub, preferred_username, groups) */
data class IdentityClaims(
    val subject: String?,
    val username: String?,
    val groups: List<String>,
)
