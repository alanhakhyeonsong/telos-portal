package io.telos.portal.common.keycloak

import io.telos.portal.common.http.JsonHttp
import java.time.Clock
import java.time.Instant
import java.util.concurrent.atomic.AtomicReference

/**
 * Keycloak 관리 API 클라이언트 (프로비저너 서비스 계정, FGAP v2, ADR 0022). 2026-11-23 실측(26.8.2):
 * - client 에 kc-admin-api 스코프가 없으면 관리 API 가 401 이다 (Ansible 이 기본 스코프로 붙인다)
 * - 시스템 그룹은 거부 정책 때문에 목록·검색에 보이지 않는다
 */
class KeycloakAdminClient(
    private val baseUrl: String,
    private val realm: String,
    private val clientId: String,
    private val clientSecret: String,
    private val clock: Clock = Clock.systemUTC(),
) {
    private val cached = AtomicReference<Pair<String, Instant>?>(null)
    private val admin =
        JsonHttp(baseUrl.trimEnd('/') + "/admin/realms/${JsonHttp.encode(realm)}", {
            mapOf(
                "Authorization" to "Bearer ${token()}",
            )
        })

    private fun token(): String {
        val now = clock.instant()
        cached.get()?.let { (value, expiresAt) -> if (expiresAt.isAfter(now.plusSeconds(REFRESH_BEFORE_SECONDS))) return value }
        val r =
            JsonHttp(baseUrl)
                .send(
                    "POST",
                    "/realms/${JsonHttp.encode(realm)}/protocol/openid-connect/token",
                    JsonHttp.form(mapOf("grant_type" to "client_credentials", "client_id" to clientId, "client_secret" to clientSecret)),
                    contentType = JsonHttp.FORM,
                ).json()
        val value = r["access_token"].asString()
        cached.set(value to now.plusSeconds(r["expires_in"].asLong()))
        return value
    }

    /** 최상위 그룹을 이름으로 찾는다 (정확히 같은 이름) */
    fun findTopLevelGroup(name: String): KeycloakGroup? =
        admin
            .send("GET", "/groups?search=${JsonHttp.encode(name)}&exact=true&briefRepresentation=false")
            .json()
            .values()
            .firstOrNull { it["name"].asString() == name && it.path("path").asString("") == "/$name" }
            ?.let { KeycloakGroup(it["id"].asString(), it["name"].asString(), it.path("description").asString(null)) }

    fun createTopLevelGroup(
        name: String,
        description: String,
    ): KeycloakGroup {
        val r = admin.send("POST", "/groups", mapOf("name" to name, "description" to description))
        val id =
            requireNotNull(r.header("Location")?.substringAfterLast('/')) { "그룹 생성 응답에 Location 이 없다" }
        return KeycloakGroup(id, name, description)
    }

    fun updateGroupDescription(
        group: KeycloakGroup,
        description: String,
    ) {
        admin.send("PUT", "/groups/${JsonHttp.encode(group.id)}", mapOf("name" to group.name, "description" to description))
    }

    /**
     * 사용자를 그룹에 넣는다. 이미 소속이어도 204 다(멱등). 2026-11-25 실측: 프로비저너 신원은 사용자·구성원 조회가 403 이고
     * (Users view 없음) 소속 추가(Users manage-group-membership + Groups manage-membership)만 된다
     */
    fun addUserToGroup(
        userId: String,
        groupId: String,
    ) {
        admin.send("PUT", "/users/${JsonHttp.encode(userId)}/groups/${JsonHttp.encode(groupId)}")
    }

    override fun toString(): String = "KeycloakAdminClient(realm=$realm, clientId=$clientId, secret=<REDACTED>)"

    private companion object {
        const val REFRESH_BEFORE_SECONDS = 30L
    }
}
