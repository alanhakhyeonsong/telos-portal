package io.telos.portal.common.harbor

import io.telos.portal.common.http.JsonHttp
import java.util.Base64

/**
 * Harbor v2.0 API 클라이언트 (프로비저너 시스템 robot, ADR 0022). 2026-11-23 실측(v2.16.0):
 * - /projects/<p>/robots 는 없어졌다. 프로젝트 robot 은 /robots?q=Level=project,ProjectID=<id> 로 거른다
 * - robot 이 만드는 robot 의 권한은 만든 robot 권한 안이어야 한다
 * - 비밀값은 robot 생성 응답에서 한 번만 나온다
 */
class HarborClient(
    baseUrl: String,
    username: String,
    password: String,
) {
    private val auth = "Basic " + Base64.getEncoder().encodeToString("$username:$password".toByteArray())
    private val http = JsonHttp(baseUrl.trimEnd('/') + "/api/v2.0", { mapOf("Authorization" to auth) })

    /**
     * 이름으로 정확히 찾는다. robot 신원으로 /projects/<없는 이름> 은 404 가 아니라 403 이라(2026-11-23 실측)
     * 있는데 권한이 없는 경우와 구분할 수 없다. 그래서 목록 검색(project:list) 뒤 같은 이름을 고른다
     */
    fun findProject(name: String): HarborProject? =
        http
            .send("GET", "/projects?name=${enc(name)}&page_size=100&with_detail=false")
            .json()
            .values()
            .firstOrNull { it["name"].asString() == name }
            ?.let { p ->
                HarborProject(
                    p["project_id"].asLong(),
                    p["name"].asString(),
                    p.path("metadata").path("public").asString("false") == "true",
                )
            }

    fun createProject(name: String): HarborProject {
        http.send("POST", "/projects", mapOf("project_name" to name, "metadata" to mapOf("public" to "false")))
        return requireNotNull(findProject(name)) { "생성한 프로젝트를 조회하지 못했다: $name" }
    }

    fun immutableTagPatterns(project: String): List<String> =
        http
            .send("GET", "/projects/${enc(project)}/immutabletagrules", extra = BY_NAME)
            .json()
            .values()
            .flatMap { rule -> rule.path("tag_selectors").values().map { it["pattern"].asString() } }

    fun addImmutableTagRule(
        project: String,
        pattern: String,
    ) {
        http.send(
            "POST",
            "/projects/${enc(project)}/immutabletagrules",
            mapOf(
                "disabled" to false,
                "action" to "immutable",
                "template" to "immutable_template",
                "tag_selectors" to listOf(mapOf("kind" to "doublestar", "decoration" to "matches", "pattern" to pattern)),
                "scope_selectors" to
                    mapOf("repository" to listOf(mapOf("kind" to "doublestar", "decoration" to "repoMatches", "pattern" to "**"))),
            ),
            extra = BY_NAME,
        )
    }

    fun listProjectRobots(projectId: Long): List<HarborRobot> =
        http
            .send("GET", "/robots?page_size=100&q=" + enc("Level=project,ProjectID=$projectId"))
            .json()
            .values()
            .map { r ->
                HarborRobot(
                    id = r["id"].asLong(),
                    name = r["name"].asString(),
                    actions =
                        r
                            .path("permissions")
                            .values()
                            .flatMap { p -> p.path("access").values().map { it["action"].asString() } }
                            .toSet(),
                    expiresAt = r.path("expires_at").asLong(-1).takeIf { it > 0 },
                    description = r.path("description").asString(""),
                )
            }

    /** 프로젝트 robot 생성. 비밀값은 이 응답에서만 받는다 */
    fun createProjectRobot(
        project: String,
        name: String,
        repositoryActions: Set<String>,
        durationDays: Int,
        description: String,
    ): HarborRobotSecret {
        val r =
            http
                .send(
                    "POST",
                    "/robots",
                    mapOf(
                        "name" to name,
                        "description" to description,
                        "duration" to durationDays,
                        "level" to "project",
                        "disable" to false,
                        "permissions" to
                            listOf(
                                mapOf(
                                    "kind" to "project",
                                    "namespace" to project,
                                    "access" to repositoryActions.sorted().map { mapOf("resource" to "repository", "action" to it) },
                                ),
                            ),
                    ),
                ).json()
        return HarborRobotSecret(
            r["id"].asLong(),
            r["name"].asString(),
            r["secret"].asString(),
            r.path("expires_at").asLong(-1).takeIf {
                it >
                    0
            },
        )
    }

    fun deleteRobot(id: Long) {
        http.send("DELETE", "/robots/$id")
    }

    fun listGroupMembers(project: String): List<HarborMember> =
        http
            .send("GET", "/projects/${enc(project)}/members?page_size=100", extra = BY_NAME)
            .json()
            .values()
            .filter { it.path("entity_type").asString("") == "g" }
            .map { HarborMember(it["id"].asLong(), it["entity_name"].asString(), it["role_id"].asInt()) }

    /** OIDC 그룹(group_type 3)을 이름으로 추가한다. Harbor 가 사용자 그룹을 함께 만든다 */
    fun addGroupMember(
        project: String,
        group: String,
        roleId: Int,
    ) {
        http.send(
            "POST",
            "/projects/${enc(project)}/members",
            mapOf("role_id" to roleId, "member_group" to mapOf("group_name" to group, "group_type" to OIDC_GROUP)),
            extra = BY_NAME,
        )
    }

    fun updateMemberRole(
        project: String,
        memberId: Long,
        roleId: Int,
    ) {
        http.send("PUT", "/projects/${enc(project)}/members/$memberId", mapOf("role_id" to roleId), extra = BY_NAME)
    }

    override fun toString(): String = "HarborClient(<REDACTED>)"

    private companion object {
        const val OIDC_GROUP = 3

        /** 프로젝트 경로의 값이 숫자여도 ID 가 아니라 이름으로 해석하게 한다 */
        val BY_NAME = mapOf("X-Is-Resource-Name" to "true")

        fun enc(s: String) = JsonHttp.encode(s)
    }
}

data class HarborProject(
    val id: Long,
    val name: String,
    val public: Boolean,
)

data class HarborRobot(
    val id: Long,
    /** robot$<project>+<name> */
    val name: String,
    val actions: Set<String>,
    val expiresAt: Long?,
    val description: String,
)

class HarborRobotSecret(
    val id: Long,
    val name: String,
    val secret: String,
    val expiresAt: Long?,
) {
    override fun toString(): String = "HarborRobotSecret(id=$id, name=$name, secret=<REDACTED>)"
}

data class HarborMember(
    val id: Long,
    val group: String,
    val roleId: Int,
)
