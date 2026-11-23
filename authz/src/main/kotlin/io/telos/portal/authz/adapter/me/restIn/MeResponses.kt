package io.telos.portal.authz.adapter.me.restIn

import io.telos.portal.authz.domain.model.Principal

/** GET /api/me 응답. 토큰·세션 값은 담지 않는다 */
data class MeResponse(
    val subject: String,
    val username: String,
    val teams: List<String>,
    val platformRoles: List<String>,
) {
    companion object {
        fun from(p: Principal) =
            MeResponse(p.subject, p.username, p.teams.map { it.value }, p.platformRoles.map { it.name.lowercase() }.sorted())
    }
}

data class ErrorResponse(
    val code: String,
    val message: String?,
)
