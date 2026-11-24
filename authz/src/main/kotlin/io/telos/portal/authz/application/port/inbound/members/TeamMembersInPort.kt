package io.telos.portal.authz.application.port.inbound.members

import io.telos.portal.authz.domain.model.TenantId

/**
 * 팀 메뉴 > 구성원 (design.md §3.13.5, iam:Read). 원본은 정책 바인딩(telos-gitops iam/bindings/<팀>.yaml)이다.
 * Keycloak 그룹의 실제 소속자 목록은 아니다(포털에 Keycloak 조회 계정이 없다). 인가는 호출하는 컨트롤러가 먼저 한다
 */
interface TeamMembersInPort {
    /** 팀 바인딩의 대상(사용자·그룹)과 역할. 바인딩이 없으면 빈 목록, 정책을 한 번도 읽지 못했으면 policyRevision 이 null 이다 */
    fun members(tenant: TenantId): TeamMembersResult
}
