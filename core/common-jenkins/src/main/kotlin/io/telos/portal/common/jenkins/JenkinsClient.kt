package io.telos.portal.common.jenkins

import io.telos.portal.common.http.JsonHttp
import io.telos.portal.common.http.ToolApiException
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

    /**
     * 파라미터 Job 실행(기본값). 큐 항목 ID 를 돌려준다. Job 이 없으면 null.
     * delay=0sec: 대기 시간 안의 같은 Job 요청을 Jenkins 가 합치지 않게 한다(2026-11-24 실측: 연달아 부르면 큐 항목이 따로 생긴다)
     */
    fun buildWithParameters(jobPath: List<String>): Long? {
        val r = http.send("POST", "${job(jobPath)}/buildWithParameters?delay=0sec", accept = setOf(NOT_FOUND))
        if (r.status == NOT_FOUND) return null
        val location = r.header("Location") ?: throw ToolApiException("POST", "${job(jobPath)}/buildWithParameters", r.status)
        return QUEUE_ID
            .find(location)
            ?.groupValues
            ?.get(1)
            ?.toLong()
            ?: throw ToolApiException("POST", "${job(jobPath)}/buildWithParameters", r.status)
    }

    /** 큐 항목. 빌드가 시작되면 executableNumber 가 있다. 항목이 큐에서 지워졌으면(시작 뒤 몇 분) null */
    fun queueItem(id: Long): JenkinsQueueItem? {
        val r = http.send("GET", "/queue/item/$id/api/json", accept = setOf(NOT_FOUND))
        if (r.status == NOT_FOUND) return null
        val j = r.json()
        return JenkinsQueueItem(
            id = j["id"].asLong(),
            cancelled = j.path("cancelled").asBoolean(false),
            executableNumber =
                j
                    .path("executable")
                    .path("number")
                    .takeIf { it.isNumber }
                    ?.asLong(),
            taskUrl = j.path("task").path("url").asString(""),
        )
    }

    /** 빌드 중단. 받아들이면(302) true, 빌드가 없으면 false. 끝난 빌드도 302 다 */
    fun stop(
        jobPath: List<String>,
        number: Long,
    ): Boolean = http.send("POST", "${job(jobPath)}/$number/stop", accept = setOf(FOUND, NOT_FOUND)).status != NOT_FOUND

    /**
     * 빌드 로그를 start 바이트부터 읽는다(progressiveText). 빌드가 없으면 null.
     * 2026-11-24 실측: X-Text-Size 가 다음 start, 진행 중이면 X-More-Data: true. 본문에 Jenkins 주석(ESC[8mha:...ESC[0m)이 섞인다
     */
    fun progressiveText(
        jobPath: List<String>,
        number: Long,
        start: Long,
    ): JenkinsLogChunk? {
        val r =
            http.send(
                "GET",
                "${job(jobPath)}/$number/logText/progressiveText?start=$start",
                accept = setOf(NOT_FOUND),
                extra = mapOf("Accept" to "text/plain"),
            )
        if (r.status == NOT_FOUND) return null
        val next = r.header("X-Text-Size")?.toLongOrNull() ?: start
        return JenkinsLogChunk(r.body, next, r.header("X-More-Data").toBoolean())
    }

    private fun job(path: List<String>): String = path.joinToString("") { "/job/${JsonHttp.encode(it)}" }

    private companion object {
        const val NOT_FOUND = 404
        const val FOUND = 302
        val QUEUE_ID = Regex("/queue/item/(\\d+)/?$")
    }
}
