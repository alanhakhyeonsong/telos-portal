package io.telos.portal.authz.application.service

import io.telos.portal.authz.AuthzPolicyEnabled
import io.telos.portal.authz.application.port.inbound.members.MemberResult
import io.telos.portal.authz.application.port.inbound.members.RoleResult
import io.telos.portal.authz.application.port.inbound.members.TeamMembersInPort
import io.telos.portal.authz.application.port.inbound.members.TeamMembersResult
import io.telos.portal.authz.application.service.support.PolicyStore
import io.telos.portal.authz.domain.model.Role
import io.telos.portal.authz.domain.model.SubjectKind
import io.telos.portal.authz.domain.model.TenantId
import org.springframework.stereotype.Service

/**
 * 구성원 조회 (5-5 P6). 메모리 정책에서 그 팀 바인딩만 읽는다(외부 호출 없음). 플랫폼 바인딩(tenant 없음)과 다른 팀 바인딩은 담지 않는다
 */
@Service
@AuthzPolicyEnabled
class TeamMembersUseCase(
    private val store: PolicyStore,
) : TeamMembersInPort {
    override fun members(tenant: TenantId): TeamMembersResult {
        val group = "$TEAM_GROUP_PREFIX$tenant"
        val set = store.current() ?: return TeamMembersResult(null, group, emptyList(), emptyList())
        val rank = rank(set.roles)
        val grants = set.bindings.filter { it.tenant == tenant }.flatMap { it.grants }
        val members =
            grants
                .flatMap { g -> g.subjects.map { it to g } }
                .groupBy({ it.first }, { it.second })
                .map { (subject, gs) ->
                    MemberResult(
                        kind = subject.kind,
                        name = subject.name,
                        roles = gs.mapNotNull { it.role }.distinct().sortedByDescending { rank[it] ?: -1 },
                        policies = gs.flatMap { it.policies }.distinct().sorted(),
                    )
                }.sortedWith(
                    compareByDescending<MemberResult> { m -> m.roles.maxOfOrNull { rank[it] ?: -1 } ?: -1 }
                        .thenBy { it.kind != SubjectKind.GROUP }
                        .thenBy { it.name },
                )
        val roles =
            set.roles.values
                .filter { it.name in rank || members.any { m -> it.name in m.roles } }
                .sortedByDescending { rank[it.name] ?: -1 }
                .map { RoleResult(it.name, it.inherits) }
        return TeamMembersResult(set.revision, group, members, roles)
    }

    /** 계층 깊이(viewer 0, developer 1, ...). 계층 밖(아무도 물려받지 않고 아무것도 물려받지 않는 platform-operator)은 빠진다 */
    private fun rank(roles: Map<String, Role>): Map<String, Int> {
        val inherited = roles.values.mapNotNull { it.inherits }.toSet()
        return roles.values
            .filter { it.inherits != null || it.name in inherited }
            .associate { role ->
                var depth = 0
                var cursor = role.inherits
                while (cursor != null && depth <= roles.size) {
                    depth++
                    cursor = roles[cursor]?.inherits
                }
                role.name to depth
            }
    }

    private companion object {
        const val TEAM_GROUP_PREFIX = "tenant-"
    }
}
