package io.telos.portal.common.jenkins

import com.github.tomakehurst.wiremock.WireMockServer
import com.github.tomakehurst.wiremock.client.WireMock.aResponse
import com.github.tomakehurst.wiremock.client.WireMock.equalTo
import com.github.tomakehurst.wiremock.client.WireMock.get
import com.github.tomakehurst.wiremock.client.WireMock.post
import com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo
import com.github.tomakehurst.wiremock.core.WireMockConfiguration.options
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.time.Instant

/** Jenkins REST 계약 (2026-11-24 실측 응답 모양, 멀티브랜치 team-sample/sample-app/main) */
class JenkinsClientTest {
    private val server = WireMockServer(options().dynamicPort())
    private lateinit var client: JenkinsClient
    private val path = listOf("team-sample", "sample-app", "main")

    @BeforeEach
    fun start() {
        server.start()
        client = JenkinsClient(server.baseUrl()) { "tok" }
    }

    @AfterEach
    fun stop() = server.stop()

    @Test
    fun `최근 빌드를 읽고 BuildData 마다 원격 주소를 함께 준다`() {
        server.stubFor(
            get(urlPathEqualTo("/job/team-sample/job/sample-app/job/main/api/json"))
                .withHeader("Authorization", equalTo("Bearer tok"))
                .withQueryParam("tree", equalTo(TREE))
                .willReturn(aResponse().withBody(BUILDS)),
        )
        val builds = client.recentBuilds(path, 3)!!
        builds.size shouldBe 3
        builds[0].number shouldBe 43
        builds[0].inProgress shouldBe true
        builds[0].result.shouldBeNull()
        builds[1].result shouldBe "SUCCESS"
        builds[1].startedAt shouldBe Instant.ofEpochMilli(1795439398802)
        builds[1].durationMillis shouldBe 298224
        builds[1].artifacts shouldBe listOf(".telos/sbom/sbom.cdx.json", "deploy.json", "image.json")
        builds[1].revisions shouldBe
            listOf(
                JenkinsRevision("ee9c25ff741aacc8c74a0e85821ef4995ef3cb85", listOf("git@github.com:o/telos-platform.git")),
                JenkinsRevision("073cde95230c47add83a1a9bf4d75fa1d0becb71", listOf("git@github.com:o/telos-sample-app.git")),
            )
        builds[2].result shouldBe "FAILURE"
        builds[2].artifacts shouldBe emptyList()
    }

    @Test
    fun `없는 Job 은 null, 없는 artifact 도 null`() {
        server.stubFor(get(urlPathEqualTo("/job/team-sample/job/nope/job/main/api/json")).willReturn(aResponse().withStatus(404)))
        server.stubFor(
            get(urlPathEqualTo("/job/team-sample/job/sample-app/job/main/41/artifact/image.json")).willReturn(aResponse().withStatus(404)),
        )
        client.recentBuilds(listOf("team-sample", "nope", "main"), 3).shouldBeNull()
        client.artifactJson(path, 41, "image.json").shouldBeNull()
    }

    @Test
    fun `artifact JSON 을 읽는다`() {
        server.stubFor(
            get(urlPathEqualTo("/job/team-sample/job/sample-app/job/main/42/artifact/deploy.json"))
                .willReturn(
                    aResponse().withBody("""{"env":"alpha","deployTag":"alpha-main-1","digest":"sha256:x","gitopsCommit":"abc"}"""),
                ),
        )
        client.artifactJson(path, 42, "deploy.json")!!["gitopsCommit"].asString() shouldBe "abc"
    }

    @Test
    fun `실행은 큐 항목 ID, 큐 항목은 시작되면 빌드 번호를 준다`() {
        server.stubFor(
            post(urlPathEqualTo("/job/team-sample/job/sample-app/job/main/buildWithParameters"))
                .withQueryParam("delay", equalTo("0sec"))
                .willReturn(aResponse().withStatus(201).withHeader("Location", "https://jenkins.ops.telos.internal/queue/item/82/")),
        )
        server.stubFor(
            get(urlPathEqualTo("/queue/item/82/api/json")).willReturn(
                aResponse().withBody(
                    """{"_class":"hudson.model.Queue${'$'}LeftItem","id":82,"blocked":false,"buildable":false,"cancelled":false,"why":null,
                       "task":{"name":"main","url":"https://jenkins.ops.telos.internal/job/team-sample/job/sample-app/job/main/"},
                       "executable":{"_class":"org.jenkinsci.plugins.workflow.job.WorkflowRun","number":9}}""",
                ),
            ),
        )
        server.stubFor(
            get(urlPathEqualTo("/queue/item/83/api/json"))
                .willReturn(
                    aResponse().withBody("""{"id":83,"cancelled":false,"why":"Waiting for next available executor","executable":null}"""),
                ),
        )
        server.stubFor(get(urlPathEqualTo("/queue/item/1/api/json")).willReturn(aResponse().withStatus(404)))
        server.stubFor(
            post(urlPathEqualTo("/job/team-sample/job/nope/job/main/buildWithParameters")).willReturn(aResponse().withStatus(404)),
        )
        client.buildWithParameters(path) shouldBe 82
        client.buildWithParameters(listOf("team-sample", "nope", "main")).shouldBeNull()
        client.queueItem(82) shouldBe
            JenkinsQueueItem(82, false, 9, "https://jenkins.ops.telos.internal/job/team-sample/job/sample-app/job/main/")
        client.queueItem(83) shouldBe JenkinsQueueItem(83, false, null, "")
        client.queueItem(1).shouldBeNull()
    }

    @Test
    fun `중단은 302 면 true, 없는 빌드는 false 다`() {
        server.stubFor(post(urlPathEqualTo("/job/team-sample/job/sample-app/job/main/9/stop")).willReturn(aResponse().withStatus(302)))
        server.stubFor(post(urlPathEqualTo("/job/team-sample/job/sample-app/job/main/99999/stop")).willReturn(aResponse().withStatus(404)))
        client.stop(path, 9) shouldBe true
        client.stop(path, 99999) shouldBe false
    }

    @Test
    fun `로그는 X-Text-Size 를 다음 위치로, X-More-Data 로 진행 중을 안다`() {
        server.stubFor(
            get(urlPathEqualTo("/job/team-sample/job/sample-app/job/main/42/logText/progressiveText"))
                .withQueryParam("start", equalTo("0"))
                .willReturn(aResponse().withHeader("X-Text-Size", "11").withHeader("X-More-Data", "true").withBody("hello\nworld")),
        )
        server.stubFor(
            get(urlPathEqualTo("/job/team-sample/job/sample-app/job/main/42/logText/progressiveText"))
                .withQueryParam("start", equalTo("11"))
                .willReturn(aResponse().withHeader("X-Text-Size", "11").withBody("")),
        )
        server.stubFor(
            get(
                urlPathEqualTo("/job/team-sample/job/sample-app/job/main/9999/logText/progressiveText"),
            ).willReturn(aResponse().withStatus(404)),
        )
        val first = client.progressiveText(path, 42, 0)!!
        first.text shouldBe "hello\nworld"
        first.next shouldBe 11
        first.more shouldBe true
        val last = client.progressiveText(path, 42, 11)!!
        last.more shouldBe false
        last.text shouldBe ""
        client.progressiveText(path, 9999, 0).shouldBeNull()
    }

    private companion object {
        const val TREE =
            "builds[number,result,inProgress,timestamp,duration,artifacts[relativePath],actions[lastBuiltRevision[SHA1],remoteUrls]]{0,3}"
        val BUILDS =
            """
            {"_class":"org.jenkinsci.plugins.workflow.job.WorkflowJob","builds":[
              {"_class":"org.jenkinsci.plugins.workflow.job.WorkflowRun","number":43,"result":null,"inProgress":true,
               "timestamp":1795440000000,"duration":0,"artifacts":[],"actions":[{},{"_class":"hudson.plugins.git.util.BuildData",
               "lastBuiltRevision":{"SHA1":"ee9c25ff741aacc8c74a0e85821ef4995ef3cb85"},"remoteUrls":["git@github.com:o/telos-platform.git"]}]},
              {"_class":"org.jenkinsci.plugins.workflow.job.WorkflowRun","number":42,"result":"SUCCESS","inProgress":false,
               "timestamp":1795439398802,"duration":298224,
               "artifacts":[{"relativePath":".telos/sbom/sbom.cdx.json"},{"relativePath":"deploy.json"},{"relativePath":"image.json"}],
               "actions":[{},{"_class":"hudson.plugins.git.util.BuildData","lastBuiltRevision":{"SHA1":"ee9c25ff741aacc8c74a0e85821ef4995ef3cb85"},
               "remoteUrls":["git@github.com:o/telos-platform.git"]},{},{"_class":"hudson.plugins.git.util.BuildData",
               "lastBuiltRevision":{"SHA1":"073cde95230c47add83a1a9bf4d75fa1d0becb71"},"remoteUrls":["git@github.com:o/telos-sample-app.git"]}]},
              {"_class":"org.jenkinsci.plugins.workflow.job.WorkflowRun","number":41,"result":"FAILURE","inProgress":false,
               "timestamp":1795439163095,"duration":189581,"artifacts":[],"actions":[]}
            ]}
            """.trimIndent()
    }
}
