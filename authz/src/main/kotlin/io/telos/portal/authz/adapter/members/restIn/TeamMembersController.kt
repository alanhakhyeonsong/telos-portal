package io.telos.portal.authz.adapter.members.restIn

import io.telos.portal.authz.AuthzPolicyEnabled
import io.telos.portal.authz.adapter.common.web.AccessGuard
import io.telos.portal.authz.application.port.inbound.members.TeamMembersInPort
import io.telos.portal.authz.domain.model.TenantId
import org.springframework.beans.factory.annotation.Value
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.security.oauth2.core.oidc.user.OidcUser
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.RestController

/**
 * 팀 메뉴 > 구성원 (design.md §3.13.5). iam:Read 를 trn:telos:<mgmt>:<team>:iam/members 에 판정한다(다른 팀 404, 권한 없음 403).
 * 정책 원본이 Management 의 포털에 있어 클러스터 자리는 Management 다
 */
@RestController
@AuthzPolicyEnabled
class TeamMembersController(
    private val guard: AccessGuard,
    private val members: TeamMembersInPort,
    @param:Value("\${telos.portal.delivery.management-cluster:mgmt}") private val managementCluster: String,
) {
    @GetMapping("/api/teams/{team}/members")
    fun members(
        @AuthenticationPrincipal user: OidcUser,
        @PathVariable("team") team: String,
    ): TeamMembersResponse {
        val tenant = TenantId(team)
        guard.require(user, IAM_READ, "trn:telos:$managementCluster:$tenant:iam/members")
        return TeamMembersResponse.from(tenant, members.members(tenant))
    }

    private companion object {
        const val IAM_READ = "iam:Read"
    }
}
