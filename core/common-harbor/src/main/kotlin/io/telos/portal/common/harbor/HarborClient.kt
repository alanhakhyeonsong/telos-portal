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

    /** private, push 때 취약점 스캔(auto_scan, ADR 0029) 으로 만든다 */
    fun createProject(name: String): HarborProject {
        http.send(
            "POST",
            "/projects",
            mapOf(
                "project_name" to name,
                "metadata" to mapOf("public" to "false", HarborMetadata.AUTO_SCAN to "true"),
            ),
        )
        return requireNotNull(findProject(name)) { "생성한 프로젝트를 조회하지 못했다: $name" }
    }

    /** 프로젝트 메타데이터 (metadata:list). 목록 조회(with_detail=false)에는 메타데이터가 없어 따로 읽는다 */
    fun projectMetadata(project: String): Map<String, String> =
        http
            .send("GET", "/projects/${enc(project)}/metadatas/", extra = BY_NAME)
            .json()
            .properties()
            .associate { (key, value) -> key to value.asString() }

    /**
     * 메타데이터 값 하나를 맞춘다. 2026-11-25 실측(v2.16.0): 없는 키에 PUT 은 200 이지만 아무것도 바꾸지 않고,
     * 있는 키에 POST 는 409 다. 그래서 지금 값이 있는지 보고 POST(생성)·PUT(수정)을 고른다
     */
    fun setProjectMetadata(
        project: String,
        key: String,
        value: String,
    ) {
        if (key in projectMetadata(project)) {
            http.send("PUT", "/projects/${enc(project)}/metadatas/${enc(key)}", mapOf(key to value), extra = BY_NAME)
        } else {
            http.send("POST", "/projects/${enc(project)}/metadatas/", mapOf(key to value), extra = BY_NAME)
        }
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

    /**
     * 저장소의 아티팩트 한 쪽 (push 시각 내림차순, 태그·accessory·스캔 요약 포함). 저장소가 없으면 null.
     * 2026-11-24 실측(포털 조회 robot): SBOM attestation 은 sha256-<digest>.att 태그의 별도 아티팩트로 섞여 나오고,
     * cosign 서명은 이미지의 accessory(type signature.cosign)다. 다음 쪽이 있으면 Link rel="next" 가 온다
     */
    fun artifacts(
        project: String,
        repository: String,
        page: Int,
        pageSize: Int,
    ): HarborArtifactPage? {
        val r =
            http.send(
                "GET",
                "/projects/${enc(project)}/repositories/${enc(repository)}/artifacts?page=$page&page_size=$pageSize" +
                    "&with_tag=true&with_scan_overview=true&with_accessory=true&with_label=false&with_signature=false&sort=-push_time",
                accept = setOf(NOT_FOUND),
                extra = BY_NAME,
            )
        if (r.status == NOT_FOUND) return null
        val items =
            r.json().values().map { a ->
                HarborArtifact(
                    digest = a["digest"].asString(),
                    mediaType = a.path("media_type").asString(""),
                    tags = a.path("tags").values().map { it["name"].asString() },
                    pushTime = a.path("push_time").asString(""),
                    size = a.path("size").asLong(0),
                    accessoryTypes = a.path("accessories").values().map { it.path("type").asString("") },
                    vulnerabilities = vulnerabilities(a.path("scan_overview")),
                )
            }
        return HarborArtifactPage(items, r.header("Link")?.contains("rel=\"next\"") == true)
    }

    /** 태그나 digest 로 아티팩트가 있는지 */
    fun artifactExists(
        project: String,
        repository: String,
        reference: String,
    ): Boolean =
        http
            .send(
                "GET",
                "/projects/${enc(
                    project,
                )}/repositories/${enc(repository)}/artifacts/${enc(reference)}?with_tag=false&with_scan_overview=false",
                accept = setOf(NOT_FOUND),
                extra = BY_NAME,
            ).status != NOT_FOUND

    /**
     * 스캔 요약 (scan_overview 의 첫 보고서). 스캔이 없으면 null.
     * 모양은 Harbor API 문서 기준이다(라이브 미검증: 로컬 프로필은 스캐너 결과가 비어 있다, 2026-11-24)
     */
    private fun vulnerabilities(overview: tools.jackson.databind.JsonNode): HarborVulnerabilities? {
        val report = overview.properties().firstOrNull()?.value ?: return null
        val counts = report.path("summary").path("summary")
        return HarborVulnerabilities(
            status = report.path("scan_status").asString(""),
            severity = report.path("severity").asString(""),
            critical = counts.path("Critical").asInt(0),
            high = counts.path("High").asInt(0),
            medium = counts.path("Medium").asInt(0),
            low = counts.path("Low").asInt(0),
            total = report.path("summary").path("total").asInt(0),
        )
    }

    override fun toString(): String = "HarborClient(<REDACTED>)"

    private companion object {
        const val OIDC_GROUP = 3
        const val NOT_FOUND = 404

        /** 프로젝트 경로의 값이 숫자여도 ID 가 아니라 이름으로 해석하게 한다 */
        val BY_NAME = mapOf("X-Is-Resource-Name" to "true")

        fun enc(s: String) = JsonHttp.encode(s)
    }
}
