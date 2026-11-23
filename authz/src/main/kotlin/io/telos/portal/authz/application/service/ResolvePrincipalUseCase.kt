package io.telos.portal.authz.application.service

import io.telos.portal.authz.application.port.inbound.me.IdentityClaims
import io.telos.portal.authz.application.port.inbound.me.ResolvePrincipalInPort
import io.telos.portal.authz.domain.exception.InvalidIdentityException
import io.telos.portal.authz.domain.model.PlatformRole
import io.telos.portal.authz.domain.model.Principal
import io.telos.portal.authz.domain.model.TenantId
import org.springframework.stereotype.Service

/**
 * 그룹 클레임을 팀과 플랫폼 역할로 해석한다.
 * - 팀: tenant-<id> 그룹 (프로비저너가 만든다). 형식이 틀린 이름은 버린다
 * - 플랫폼 역할: telos-operators → OPERATOR, telos-viewers → VIEWER
 * - 기계 그룹(telos-portal-*)과 그 밖의 그룹은 무시한다. 사람 세션이 기계 그룹 권한을 얻지 않게 한다
 */
@Service
class ResolvePrincipalUseCase : ResolvePrincipalInPort {
    override fun resolve(claims: IdentityClaims): Principal {
        val subject = claims.subject?.takeIf { it.isNotBlank() } ?: throw InvalidIdentityException("로그인 신원에 subject 가 없다")
        val username = claims.username?.takeIf { it.isNotBlank() } ?: throw InvalidIdentityException("로그인 신원에 사용자 이름이 없다")
        val teams =
            claims.groups
                .asSequence()
                .map { it.removePrefix("/") }
                .filter { it.startsWith(TEAM_GROUP_PREFIX) }
                .mapNotNull { TenantId.parseOrNull(it.removePrefix(TEAM_GROUP_PREFIX)) }
                .distinct()
                .sortedBy { it.value }
                .toList()
        val roles = claims.groups.mapNotNull { PLATFORM_GROUPS[it.removePrefix("/")] }.toSet()
        return Principal(subject, username, teams, roles, claims.groups.map { it.removePrefix("/") }.toSet())
    }

    private companion object {
        const val TEAM_GROUP_PREFIX = "tenant-"
        val PLATFORM_GROUPS = mapOf("telos-operators" to PlatformRole.OPERATOR, "telos-viewers" to PlatformRole.VIEWER)
    }
}
