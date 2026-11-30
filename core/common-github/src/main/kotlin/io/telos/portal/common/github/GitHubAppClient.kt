package io.telos.portal.common.github

import io.telos.portal.common.http.JsonHttp
import io.telos.portal.common.http.ToolApiException
import tools.jackson.databind.JsonNode
import java.time.Clock
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap

/**
 * GitHub App 클라이언트 (ADR 0022). 설치 ID 는 저장하지 않고 저장소마다 조회한다.
 * 설치 토큰은 설치별로 만료 5분 전까지 메모리에 둔다. 토큰·키는 로그·예외에 넣지 않는다.
 * 2026-11-23 실측: 설치 저장소의 /installation 200, 미설치 404. 보호 없는 브랜치는 404 "Branch not protected".
 */
class GitHubAppClient(
    private val apiBase: String,
    private val jwt: AppJwt,
    private val clock: Clock = Clock.systemUTC(),
) {
    private val tokens = ConcurrentHashMap<Long, InstallationToken>()

    private fun api(bearer: () -> String) =
        JsonHttp(apiBase, { mapOf("Authorization" to "Bearer ${bearer()}", "X-GitHub-Api-Version" to API_VERSION) })

    /** 설치 정보. 미설치면 null */
    fun findInstallation(
        owner: String,
        repo: String,
    ): Long? {
        val r = api { jwt.create() }.send("GET", "/repos/${enc(owner)}/${enc(repo)}/installation", accept = setOf(NOT_FOUND))
        return if (r.status == NOT_FOUND) null else r.json()["id"].asLong()
    }

    fun branchProtected(
        installationId: Long,
        owner: String,
        repo: String,
        branch: String,
    ): Boolean {
        val r =
            api { token(installationId) }
                .send("GET", "/repos/${enc(owner)}/${enc(repo)}/branches/${enc(branch)}/protection", accept = setOf(NOT_FOUND))
        if (r.status != NOT_FOUND) return true
        // 저장소·브랜치가 없어도 404 다. 보호가 없다는 응답만 false 로 본다
        val message = r.json().path("message").asString("")
        if (message.contains("not protected", ignoreCase = true)) return false
        throw ToolApiException("GET", "/repos/$owner/$repo/branches/$branch/protection", NOT_FOUND)
    }

    fun listDeployKeys(
        installationId: Long,
        owner: String,
        repo: String,
    ): List<GitHubDeployKey> =
        api { token(installationId) }
            .send("GET", "/repos/${enc(owner)}/${enc(repo)}/keys?per_page=100")
            .json()
            .values()
            .map { GitHubDeployKey(it["id"].asLong(), it["title"].asString(), it["key"].asString(), it["read_only"].asBoolean()) }

    fun addDeployKey(
        installationId: Long,
        owner: String,
        repo: String,
        title: String,
        publicKey: String,
        readOnly: Boolean,
    ): GitHubDeployKey {
        val k =
            api { token(installationId) }
                .send(
                    "POST",
                    "/repos/${enc(owner)}/${enc(repo)}/keys",
                    mapOf("title" to title, "key" to publicKey, "read_only" to readOnly),
                ).json()
        return GitHubDeployKey(k["id"].asLong(), k["title"].asString(), k["key"].asString(), k["read_only"].asBoolean())
    }

    /**
     * 저장소 파일 원문 (contents API, raw 형식). ref 는 커밋 SHA·브랜치. 파일·ref 가 없으면 null.
     * 2026-11-24 실측: 설치 토큰으로 200 과 파일 원문, 없는 경로 404
     */
    fun rawFile(
        installationId: Long,
        owner: String,
        repo: String,
        path: String,
        ref: String,
    ): String? {
        val segments = path.split('/').joinToString("/") { enc(it) }
        val r =
            api { token(installationId) }.send(
                "GET",
                "/repos/${enc(owner)}/${enc(repo)}/contents/$segments?ref=${enc(ref)}",
                accept = setOf(NOT_FOUND),
                extra = mapOf("Accept" to RAW),
            )
        return if (r.status == NOT_FOUND) null else r.body
    }

    /**
     * 두 커밋의 관계 (compare API status: ahead, behind, identical, diverged). head 가 base 를 포함하면 ahead 또는 identical 이다.
     * 커밋이 없으면 null. 2026-11-24 실측: 없는 커밋 404
     */
    fun compareStatus(
        installationId: Long,
        owner: String,
        repo: String,
        base: String,
        head: String,
    ): String? {
        val r =
            api { token(installationId) }
                .send("GET", "/repos/${enc(owner)}/${enc(repo)}/compare/${enc(base)}...${enc(head)}?per_page=1", accept = setOf(NOT_FOUND))
        return if (r.status == NOT_FOUND) null else r.json().path("status").asString(null)
    }

    /** 파일의 blob sha (내용을 바꿀 때 낙관적 잠금 값). 없으면 null. 2026-11-24 실측: contents 메타의 sha */
    fun fileSha(
        installationId: Long,
        owner: String,
        repo: String,
        path: String,
        ref: String,
    ): String? {
        val segments = path.split('/').joinToString("/") { enc(it) }
        val r =
            api {
                token(installationId)
            }.send("GET", "/repos/${enc(owner)}/${enc(repo)}/contents/$segments?ref=${enc(ref)}", accept = setOf(NOT_FOUND))
        return if (r.status == NOT_FOUND) null else r.json().path("sha").asString(null)
    }

    /**
     * 파일 내용을 바꾸는 커밋을 브랜치에 만든다(contents API). sha 는 바꾸기 전 blob sha 다(그사이 바뀌었으면 GitHub 가 409).
     * 새 파일이면 sha 를 null 로 준다(본문에서 뺀다. 그사이 같은 경로가 생겼으면 GitHub 가 422, 문서 기준).
     * 만든 커밋 SHA 를 준다. 모양은 GitHub REST 문서 기준이다(라이브 미검증: 실제 저장소에 커밋이 생겨 실측하지 않았다, 2026-11-24)
     */
    fun putFile(
        installationId: Long,
        owner: String,
        repo: String,
        path: String,
        branch: String,
        content: String,
        message: String,
        sha: String?,
    ): String {
        val segments = path.split('/').joinToString("/") { enc(it) }
        val body =
            mapOf(
                "message" to message,
                "content" to
                    java.util.Base64
                        .getEncoder()
                        .encodeToString(content.toByteArray()),
                "sha" to sha,
                "branch" to branch,
            ).filterValues { it != null }
        return api {
            token(installationId)
        }.send("PUT", "/repos/${enc(owner)}/${enc(repo)}/contents/$segments", body).json()["commit"]["sha"].asString()
    }

    /** 브랜치 head 커밋. 없으면 null. 2026-11-24 실측: git/ref/heads/<branch> 의 object.sha, 없는 ref 는 404 */
    fun branchHead(
        installationId: Long,
        owner: String,
        repo: String,
        branch: String,
    ): String? {
        val r =
            api {
                token(installationId)
            }.send("GET", "/repos/${enc(owner)}/${enc(repo)}/git/ref/heads/${refPath(branch)}", accept = setOf(NOT_FOUND))
        return if (r.status == NOT_FOUND) null else r.json()["object"]["sha"].asString()
    }

    /** 브랜치를 만든다. 이미 있으면 GitHub 가 422 (ToolApiException). 2026-11-28 실측(팀 등록 브랜치 portal/register-tenant-<id>), 이미 있는 경우의 422 는 문서 기준 */
    fun createBranch(
        installationId: Long,
        owner: String,
        repo: String,
        branch: String,
        fromSha: String,
    ) {
        api { token(installationId) }.send(
            "POST",
            "/repos/${enc(owner)}/${enc(repo)}/git/refs",
            mapOf(
                "ref" to "refs/heads/$branch",
                "sha" to fromSha,
            ),
        )
    }

    /** PR 을 만들고 주소(html_url)를 준다. 모양은 문서 기준(라이브 미검증) */
    fun createPullRequest(
        installationId: Long,
        owner: String,
        repo: String,
        head: String,
        base: String,
        title: String,
        body: String,
    ): String =
        api { token(installationId) }
            .send(
                "POST",
                "/repos/${enc(owner)}/${enc(repo)}/pulls",
                mapOf("title" to title, "head" to head, "base" to base, "body" to body),
            ).json()["html_url"]
            .asString()

    /** PR 을 만들고 번호·주소를 준다(팀 등록 응답에 PR 번호가 필요하다). 2026-11-28 실측(작성자 app/telos-portal-nhncloud) */
    fun openPullRequest(
        installationId: Long,
        owner: String,
        repo: String,
        head: String,
        base: String,
        title: String,
        body: String,
    ): GitHubPullRequest {
        val pr =
            api { token(installationId) }
                .send(
                    "POST",
                    "/repos/${enc(owner)}/${enc(repo)}/pulls",
                    mapOf("title" to title, "head" to head, "base" to base, "body" to body),
                ).json()
        return GitHubPullRequest(pr["number"].asLong(), pr["html_url"].asString(), open = true, merged = false, head = head)
    }

    /**
     * base 브랜치로 가는 열린 PR, 최근 것부터 최대 100개(팀 등록 중인 PR 찾기). head 는 PR 브랜치 이름이다.
     * 모양은 문서 기준(라이브 미검증, 2026-11-28)
     */
    fun openPullRequests(
        installationId: Long,
        owner: String,
        repo: String,
        base: String,
    ): List<GitHubPullRequest> =
        api { token(installationId) }
            .send("GET", "/repos/${enc(owner)}/${enc(repo)}/pulls?state=open&base=${enc(base)}&per_page=100")
            .json()
            .values()
            .map(::toPullRequest)

    /**
     * 디렉토리 바로 아래 파일 이름(contents API 목록, 하위 디렉토리는 뺀다). 디렉토리·ref 가 없으면 null.
     * 모양은 문서 기준(라이브 미검증, 2026-11-28): 디렉토리 경로는 배열, 항목의 type 은 file·dir
     */
    fun listFiles(
        installationId: Long,
        owner: String,
        repo: String,
        path: String,
        ref: String,
    ): List<String>? {
        val segments = path.split('/').joinToString("/") { enc(it) }
        val r =
            api { token(installationId) }
                .send("GET", "/repos/${enc(owner)}/${enc(repo)}/contents/$segments?ref=${enc(ref)}", accept = setOf(NOT_FOUND))
        if (r.status == NOT_FOUND) return null
        return r
            .json()
            .values()
            .filter { it.path("type").asString("") == "file" }
            .map { it["name"].asString() }
    }

    /**
     * parent 커밋 위에 파일 여러 개를 더하거나 바꾸는 커밋 하나를 만들고 SHA 를 준다(git data API: 커밋의 tree → 새 tree → 새 커밋).
     * 브랜치는 움직이지 않는다(createBranch 로 가리킨다). 2026-11-28 실측(팀 등록 커밋 1개·파일 2개)
     */
    fun createCommit(
        installationId: Long,
        owner: String,
        repo: String,
        parentSha: String,
        files: Map<String, String>,
        message: String,
    ): String {
        val http = api { token(installationId) }
        val base = "/repos/${enc(owner)}/${enc(repo)}/git"
        val baseTree = http.send("GET", "$base/commits/${enc(parentSha)}").json()["tree"]["sha"].asString()
        val tree =
            http
                .send(
                    "POST",
                    "$base/trees",
                    mapOf(
                        "base_tree" to baseTree,
                        "tree" to
                            files.map { (path, content) ->
                                mapOf("path" to path, "mode" to FILE_MODE, "type" to "blob", "content" to content)
                            },
                    ),
                ).json()["sha"]
                .asString()
        return http
            .send("POST", "$base/commits", mapOf("message" to message, "tree" to tree, "parents" to listOf(parentSha)))
            .json()["sha"]
            .asString()
    }

    /** 브랜치를 지운다. 없으면 false. 모양은 문서 기준(라이브 미검증: 204, 없는 ref 422) */
    fun deleteBranch(
        installationId: Long,
        owner: String,
        repo: String,
        branch: String,
    ): Boolean =
        api { token(installationId) }
            .send("DELETE", "/repos/${enc(owner)}/${enc(repo)}/git/refs/heads/${refPath(branch)}", accept = setOf(UNPROCESSABLE))
            .status != UNPROCESSABLE

    /** 같은 저장소 브랜치에서 연 PR, 최근 것부터 최대 10개(열림·닫힘 모두). 모양은 문서 기준(라이브 미검증) */
    fun pullRequests(
        installationId: Long,
        owner: String,
        repo: String,
        branch: String,
    ): List<GitHubPullRequest> =
        api { token(installationId) }
            .send("GET", "/repos/${enc(owner)}/${enc(repo)}/pulls?head=${enc("$owner:$branch")}&state=all&per_page=10")
            .json()
            .values()
            .map(::toPullRequest)

    private fun toPullRequest(it: JsonNode) =
        GitHubPullRequest(
            number = it["number"].asLong(),
            url = it["html_url"].asString(),
            open = it["state"].asString() == "open",
            merged = it.path("merged_at").let { m -> !m.isNull && !m.isMissingNode },
            head = it.path("head").path("ref").asString(""),
        )

    /** Git HTTPS 읽기(JGit)용 설치 토큰. 사용자 이름은 x-access-token */
    fun token(installationId: Long): String {
        val cached = tokens[installationId]
        if (cached != null && cached.expiresAt.isAfter(clock.instant().plusSeconds(REFRESH_BEFORE_SECONDS))) return cached.value
        val r = api { jwt.create() }.send("POST", "/app/installations/$installationId/access_tokens").json()
        val fresh = InstallationToken(r["token"].asString(), Instant.parse(r["expires_at"].asString()))
        tokens[installationId] = fresh
        return fresh.value
    }

    private class InstallationToken(
        val value: String,
        val expiresAt: Instant,
    ) {
        override fun toString(): String = "InstallationToken(<REDACTED>, expiresAt=$expiresAt)"
    }

    private companion object {
        const val API_VERSION = "2022-11-28"
        const val RAW = "application/vnd.github.raw+json"
        const val NOT_FOUND = 404
        const val UNPROCESSABLE = 422
        const val FILE_MODE = "100644"
        const val REFRESH_BEFORE_SECONDS = 300L

        fun enc(s: String) = JsonHttp.encode(s)

        /** 브랜치 이름의 / 는 ref 경로 구분자로 남긴다(telos/connect/<app>) */
        fun refPath(branch: String) = branch.split('/').joinToString("/") { enc(it) }
    }
}
