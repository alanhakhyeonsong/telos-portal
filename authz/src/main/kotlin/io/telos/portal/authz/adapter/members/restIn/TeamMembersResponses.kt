package io.telos.portal.authz.adapter.members.restIn

import io.telos.portal.authz.application.port.inbound.members.TeamMembersResult
import io.telos.portal.authz.domain.model.TenantId

/** 구성원 응답. kind 는 열거 값이라 UPPER_SNAKE_CASE(USER, GROUP)다 (CLAUDE.md §5-1) */
data class TeamMembersResponse(
    val team: String,
    val policyRevision: String?,
    val teamGroup: String,
    val members: List<MemberResponse>,
    val roles: List<RoleResponse>,
) {
    companion object {
        fun from(
            tenant: TenantId,
            r: TeamMembersResult,
        ) = TeamMembersResponse(
            team = tenant.value,
            policyRevision = r.policyRevision,
            teamGroup = r.teamGroup,
            members = r.members.map { MemberResponse(it.kind.name, it.name, it.roles, it.policies) },
            roles = r.roles.map { RoleResponse(it.name, it.inherits) },
        )
    }
}

data class MemberResponse(
    val kind: String,
    val name: String,
    val roles: List<String>,
    val policies: List<String>,
)

data class RoleResponse(
    val name: String,
    val inherits: String?,
)
