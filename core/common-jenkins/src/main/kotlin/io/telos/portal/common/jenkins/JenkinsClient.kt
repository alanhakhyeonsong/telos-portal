package io.telos.portal.common.jenkins

import io.telos.portal.common.http.JsonHttp
import tools.jackson.databind.JsonNode
import java.time.Instant

/**
 * Jenkins 조회 클라이언트 (포털 조회 계정 telos-portal-ci-read, JWT Auth Filter, 5-5 P1). 인증은 Bearer 토큰 공급자로 받는다.
 * 2026-11-24 실측(멀티브랜치 <tenant>/<app>/<branch>):
 * - 빌드의 BuildData 는 공유 라이브러리 체크아웃과 앱 소스 체크아웃 두 개다. 순서에 기대지 말고 remoteUrls 로 고른다
 * - 성공 빌드의 artifacts 는 image.json, deploy.json(자동 배포했을 때), SBOM. 실패 빌드는 비어 있고 artifact 요청은 404
 * - 없는 Job 은 404
 */
class JenkinsClient(
    baseUrl: String,
    bearer: () -> String,
) {
    private val http = JsonHttp(baseUrl, { mapOf("Authorization" to "Bearer ${bearer()}") })

    /** Job 경로(폴더, Job, 브랜치)의 최근 빌드, 최신 것부터 limit 개. Job 이 없으면 null */
    fun recentBuilds(
        jobPath: List<String>,
        limit: Int,
    ): List<JenkinsBuild>? {
        // tree 의 [] {} 는 URI 에 그대로 쓸 수 없어 인코딩한다
        val tree =
            "builds%5Bnumber,result,inProgress,timestamp,duration,artifacts%5BrelativePath%5D," +
                "actions%5BlastBuiltRevision%5BSHA1%5D,remoteUrls%5D%5D%7B0,$limit%7D"
        val r = http.send("GET", "${job(jobPath)}/api/json?tree=$tree", accept = setOf(NOT_FOUND))
        if (r.status == NOT_FOUND) return null
        return r.json().path("builds").values().map { b ->
            JenkinsBuild(
                number = b["number"].asLong(),
                result = b.path("result").takeUnless { it.isNull || it.isMissingNode }?.asString(),
                inProgress = b.path("inProgress").asBoolean(false),
                startedAt = Instant.ofEpochMilli(b["timestamp"].asLong()),
                durationMillis = b.path("duration").asLong(0),
                artifacts = b.path("artifacts").values().map { it["relativePath"].asString() },
                revisions =
                    b.path("actions").values().filter { it.has("lastBuiltRevision") }.map { a ->
                        JenkinsRevision(a["lastBuiltRevision"]["SHA1"].asString(), a.path("remoteUrls").values().map { it.asString() })
                    },
            )
        }
    }

    /** 빌드가 보관한 JSON 파일. 없으면 null */
    fun artifactJson(
        jobPath: List<String>,
        number: Long,
        relativePath: String,
    ): JsonNode? {
        val file = relativePath.split('/').joinToString("/") { JsonHttp.encode(it) }
        val r = http.send("GET", "${job(jobPath)}/$number/artifact/$file", accept = setOf(NOT_FOUND))
        return if (r.status == NOT_FOUND) null else r.json()
    }

    private fun job(path: List<String>): String = path.joinToString("") { "/job/${JsonHttp.encode(it)}" }

    private companion object {
        const val NOT_FOUND = 404
    }
}
