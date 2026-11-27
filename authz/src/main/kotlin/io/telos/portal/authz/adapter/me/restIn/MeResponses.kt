package io.telos.portal.authz.adapter.me.restIn

import io.telos.portal.authz.application.port.inbound.permissions.PermissionsResult
import io.telos.portal.authz.domain.model.Principal

/**
 * GET /api/me 응답. 토큰·세션 값은 담지 않는다. platformRoles 는 열거 값이라 UPPER_SNAKE_CASE 다 (CLAUDE.md §5-1).
 * environments 는 CLUSTER_ID → 논리 환경 대응표다. 화면은 경로의 환경(CLUSTER_ID)으로 판정용 TRN 을 만들 때 이 값을 쓴다 (ADR 0031)
 */
data class MeResponse(
    val subject: String,
    val username: String,
    val teams: List<String>,
    val platformRoles: List<String>,
    val environments: Map<String, String>,
) {
    companion object {
        fun from(
            p: Principal,
            environments: Map<String, String>,
        ) = MeResponse(p.subject, p.username, p.teams.map { it.value }, p.platformRoles.map { it.name }.sorted(), environments)
    }
}

/** GET /api/me/permissions 응답 (design.md §3.13.5) */
data class PermissionsResponse(
    val subject: String,
    val teams: List<String>,
    val policyRevision: String?,
    val ttlSeconds: Int,
    val products: Map<String, Boolean>,
    val resources: List<ResourcePermissionsResponse>,
) {
    companion object {
        /** 브라우저 캐시 수명. 정책 revision 헤더가 바뀌면 이보다 먼저 다시 받는다 */
        const val TTL_SECONDS = 60

        fun from(
            p: Principal,
            v: PermissionsResult,
        ) = PermissionsResponse(
            p.subject,
            p.teams.map { it.value },
            v.policyRevision,
            TTL_SECONDS,
            v.products,
            v.resources.map { ResourcePermissionsResponse(it.resource, it.allowed, it.denied) },
        )
    }
}

data class ResourcePermissionsResponse(
    val resource: String,
    val allowed: List<String>,
    val denied: List<String>,
)
