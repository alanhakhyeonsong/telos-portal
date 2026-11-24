package io.telos.portal.provisioner.application.port.outbound.identity

/** 팀 그룹 (design.md §3.13, D1). 1차 구현은 Keycloak. 시스템 그룹은 도구 권한으로 막혀 보이지 않는다. */
interface IdentityOutPort {
    /** 최상위 그룹을 이름으로 찾는다. 없으면 null */
    fun findGroup(name: String): TeamGroup?

    /** 최상위 그룹을 만든다. 호출자가 findGroup 으로 없음을 먼저 확인한다 */
    fun createGroup(
        name: String,
        description: String,
    ): TeamGroup

    /** 그룹 설명(테넌트 표시 이름)만 바꾼다 */
    fun updateGroupDescription(
        group: TeamGroup,
        description: String,
    )
}
