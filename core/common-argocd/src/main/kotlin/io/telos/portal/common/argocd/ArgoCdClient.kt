package io.telos.portal.common.argocd

import io.telos.portal.common.http.HttpResult
import io.telos.portal.common.http.JsonHttp
import io.telos.portal.common.http.ToolApiException
import tools.jackson.databind.JsonNode
import java.time.Instant

/**
 * Argo CD 조회 클라이언트 (포털 조회 계정 telos-portal-cd-read, Keycloak OIDC 토큰, 5-5 P1). 인증은 Bearer 토큰 공급자로 받는다.
 * 2026-11-24 실측(v3, 다중 소스 Application): status.sync.revisions 는 spec.sources 와 같은 순서다(차트 버전, values 저장소 커밋).
 * values 저장소 리비전은 그 저장소 main 의 최신 커밋이라 앱과 관계없는 커밋일 수도 있다
 */
class ArgoCdClient(
    baseUrl: String,
    bearer: () -> String,
) {
    private val http = JsonHttp(baseUrl, { mapOf("Authorization" to "Bearer ${bearer()}") })

    /** 라벨 선택자에 맞는 Application. 조회 권한 밖의 Application 은 Argo CD 가 빼고 준다 */
    fun applications(selector: String): List<ArgoApplication> =
        http
            .send("GET", "/api/v1/applications?selector=${JsonHttp.encode(selector)}")
            .json()
            .path("items")
            .values()
            .map(::toApplication)

    /**
     * 이름으로 Application 하나. 없거나 조회 권한 밖이면 null.
     * Argo CD 는 권한 밖 Application 의 존재를 알리지 않으려고 없는 이름에도 403 을 준다 (2026-11-24 실측)
     */
    fun application(name: String): ArgoApplication? {
        val r = http.send("GET", "/api/v1/applications/${JsonHttp.encode(name)}", accept = setOf(FORBIDDEN, NOT_FOUND))
        return if (r.status == FORBIDDEN || r.status == NOT_FOUND) null else toApplication(r.json())
    }

    /**
     * Application 을 다시 비교하게 한다(GET ?refresh=hard|normal). hard 는 매니페스트 캐시를 버리고 소스를 다시 렌더링한다.
     * Argo CD 서버는 applications get 권한으로 refresh 를 받는다(조회 계정으로 충분하다). 요청했으면 true, 없거나 권한 밖이면 false (application 과 같은 관례).
     * 점진 배포 전략 커밋 뒤 오래된 매니페스트·diff 캐시로 HTTPRoute 를 건너뛴 동기화를 막는다 (ADR 0035, 2026-11-30 실측)
     */
    fun refresh(
        name: String,
        hard: Boolean,
    ): Boolean {
        val mode = if (hard) "hard" else "normal"
        val r = http.send("GET", "/api/v1/applications/${JsonHttp.encode(name)}?refresh=$mode", accept = setOf(FORBIDDEN, NOT_FOUND))
        return r.status != FORBIDDEN && r.status != NOT_FOUND
    }

    /**
     * AppProject 하나(조회 역할 projects get). 없거나 권한 밖이면 null.
     * 응답 모양은 AppProject 리소스(spec.sourceRepos, spec.destinations[].name) 그대로다
     */
    fun project(name: String): ArgoProject? {
        val r = http.send("GET", "/api/v1/projects/${JsonHttp.encode(name)}", accept = setOf(FORBIDDEN, NOT_FOUND))
        if (r.status == FORBIDDEN || r.status == NOT_FOUND) return null
        return toProject(name, r.json())
    }

    /** 조회할 수 있는 AppProject 전부. 조회 권한 밖의 프로젝트는 Argo CD 가 빼고 준다 (applications 와 같다) */
    fun projects(): List<ArgoProject> =
        http
            .send("GET", "/api/v1/projects")
            .json()
            .path("items")
            .values()
            .mapNotNull { p -> p.path("metadata").text("name")?.let { toProject(it, p) } }

    /**
     * Application 이 관리하는 리소스(자식 포함)의 live manifest. 없거나 권한 밖이면 null (application 과 같은 관례).
     * 응답의 manifest 는 JSON 문자열이라 한 번 더 읽는다 (2026-11-30 실측: 조회 계정 applications get 으로 200, ADR 0035)
     */
    fun resource(
        application: String,
        ref: ArgoResourceRef,
    ): JsonNode? {
        val path = resourcePath(application, ref, "")
        val r = http.send("GET", path, accept = setOf(FORBIDDEN, NOT_FOUND, BAD_REQUEST))
        if (missing(r, "GET", path)) return null
        val manifest = r.json().text("manifest") ?: return null
        return http.mapper.readTree(manifest)
    }

    /**
     * 리소스 액션 실행(예: Rollout resume, promote-full, abort). 본문은 액션 이름 JSON 문자열이다.
     * 실행했으면 true, 리소스가 없거나 권한 밖이면 false (application 과 같은 관례: Argo CD 는 권한 밖을 403 으로 답한다).
     * 액션 이름은 허용 문자(소문자, 하이픈)만 받는다
     */
    fun runResourceAction(
        application: String,
        ref: ArgoResourceRef,
        action: String,
    ): Boolean {
        require(ACTION.matches(action)) { "액션 이름 형식이 아니다" }
        val path = resourcePath(application, ref, "/actions")
        val r =
            http.send(
                "POST",
                path,
                http.mapper.writeValueAsString(action),
                accept = setOf(FORBIDDEN, NOT_FOUND, BAD_REQUEST),
            )
        return !missing(r, "POST", path)
    }

    /**
     * 없음·권한 밖 판정. Argo CD 는 Application 이 아직 만들지 않은 리소스(원하는 상태에만 있음)를
     * 404 가 아니라 400 InvalidArgument "... not found as part of application ..." 로 답한다
     * (2026-11-30 실측: 롤링 → 블루그린 커밋 직후 Rollout 생성 전). 그 밖의 400 은 그대로 실패다
     */
    private fun missing(
        r: HttpResult,
        method: String,
        path: String,
    ): Boolean =
        when (r.status) {
            FORBIDDEN, NOT_FOUND -> true
            BAD_REQUEST -> r.body.contains(NOT_PART_OF_APPLICATION) || throw ToolApiException(method, path.substringBefore('?'), r.status)
            else -> false
        }

    private fun resourcePath(
        application: String,
        ref: ArgoResourceRef,
        suffix: String,
    ): String {
        val query =
            listOf(
                "namespace" to ref.namespace,
                "resourceName" to ref.name,
                "version" to ref.version,
                "kind" to ref.kind,
                "group" to ref.group,
            ).joinToString("&") { (k, v) -> "$k=${JsonHttp.encode(v)}" }
        return "/api/v1/applications/${JsonHttp.encode(application)}/resource$suffix?$query"
    }

    private fun toProject(
        name: String,
        p: JsonNode,
    ): ArgoProject {
        val spec = p.path("spec")
        return ArgoProject(
            name = name,
            sourceRepos = spec.path("sourceRepos").values().map { it.asString() },
            destinationNames = spec.path("destinations").values().mapNotNull { it.text("name") },
        )
    }

    private fun toApplication(a: JsonNode): ArgoApplication {
        val status = a.path("status")
        val spec = a.path("spec")
        val sources =
            if (spec.has("sources")) {
                spec["sources"].values().map { ArgoSource(it.path("repoURL").asString(""), it.text("ref")) }
            } else {
                listOf(ArgoSource(spec.path("source").path("repoURL").asString(""), null))
            }
        val sync = status.path("sync")
        return ArgoApplication(
            name = a["metadata"]["name"].asString(),
            labels = a["metadata"].path("labels").properties().associate { (k, v) -> k to v.asString() },
            sources = sources,
            syncStatus = sync.text("status"),
            syncRevisions =
                if (sync.has(
                        "revisions",
                    )
                ) {
                    sync["revisions"].values().map { it.asString() }
                } else {
                    listOfNotNull(sync.text("revision"))
                },
            healthStatus = status.path("health").text("status"),
            operationPhase = status.path("operationState").text("phase"),
            reconciledAt = status.text("reconciledAt")?.let(Instant::parse),
            resources =
                status.path("resources").values().mapNotNull { r ->
                    val kind = r.text("kind") ?: return@mapNotNull null
                    val name = r.text("name") ?: return@mapNotNull null
                    ArgoResourceRef(r.text("group") ?: "", r.text("version") ?: "", kind, r.text("namespace") ?: "", name)
                },
        )
    }

    private fun JsonNode.text(field: String): String? = path(field).takeUnless { it.isNull || it.isMissingNode }?.asString()

    private companion object {
        const val FORBIDDEN = 403
        const val NOT_FOUND = 404
        const val BAD_REQUEST = 400
        const val NOT_PART_OF_APPLICATION = "not found as part of application"
        val ACTION = Regex("^[a-z][a-z-]{0,62}$")
    }
}
