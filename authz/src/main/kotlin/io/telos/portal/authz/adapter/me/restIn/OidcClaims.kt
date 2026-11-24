package io.telos.portal.authz.adapter.me.restIn

import io.telos.portal.authz.application.port.inbound.me.IdentityClaims
import org.springframework.security.oauth2.core.oidc.user.OidcUser

private const val GROUPS_CLAIM = "groups"

/** 로그인 세션의 OIDC 사용자에서 신원 클레임을 꺼낸다 (Keycloak: sub, preferred_username, groups). 컨트롤러는 모두 이 경로를 쓴다 */
fun OidcUser.toIdentityClaims(): IdentityClaims = IdentityClaims(subject, preferredUsername, getClaimAsStringList(GROUPS_CLAIM).orEmpty())
