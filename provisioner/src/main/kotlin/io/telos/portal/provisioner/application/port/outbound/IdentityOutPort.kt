package io.telos.portal.provisioner.application.port.outbound

/** 팀 그룹 (design.md §3.13, D1). 1차 구현은 Keycloak. 시스템 그룹은 도구 권한으로 막혀 보이지 않는다. */
interface IdentityOutPort {
    fun findGroup(name: String): TeamGroup?

    fun createGroup(
        name: String,
        description: String,
    ): TeamGroup

    fun updateGroupDescription(
        group: TeamGroup,
        description: String,
    )
}

data class TeamGroup(
    val id: String,
    val name: String,
    val description: String?,
)
