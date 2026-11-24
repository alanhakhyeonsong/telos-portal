package io.telos.portal.authz.application.port.inbound.me

import io.telos.portal.authz.domain.model.Principal

/** 로그인 신원 해석 (design.md §3.13.2). 그룹 클레임을 팀과 플랫폼 역할로 바꾼다 */
interface ResolvePrincipalInPort {
    /** subject·사용자 이름이 없으면 InvalidIdentityException. 형식이 틀린 팀 그룹과 기계 그룹은 버린다 */
    fun resolve(claims: IdentityClaims): Principal
}
