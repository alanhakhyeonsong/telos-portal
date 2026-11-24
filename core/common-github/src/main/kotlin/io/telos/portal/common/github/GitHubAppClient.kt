package io.telos.portal.common.github

import io.telos.portal.common.http.JsonHttp
import io.telos.portal.common.http.ToolApiException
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
        const val REFRESH_BEFORE_SECONDS = 300L

        fun enc(s: String) = JsonHttp.encode(s)
    }
}
