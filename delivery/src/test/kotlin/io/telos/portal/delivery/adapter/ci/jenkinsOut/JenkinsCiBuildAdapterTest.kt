package io.telos.portal.delivery.adapter.ci.jenkinsOut

import com.github.tomakehurst.wiremock.WireMockServer
import com.github.tomakehurst.wiremock.client.WireMock.aResponse
import com.github.tomakehurst.wiremock.client.WireMock.get
import com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor
import com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo
import com.github.tomakehurst.wiremock.core.WireMockConfiguration.options
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import io.telos.portal.delivery.adapter.support.ToolStubs
import io.telos.portal.delivery.application.port.outbound.ci.CiDeployment
import io.telos.portal.delivery.domain.model.AppName
import io.telos.portal.delivery.domain.model.BuildResult
import io.telos.portal.delivery.domain.model.CommitSha
import io.telos.portal.delivery.domain.model.EnvironmentId
import io.telos.portal.delivery.domain.model.ImageDigest
import io.telos.portal.delivery.domain.model.ImageInfo
import io.telos.portal.delivery.domain.model.TenantId
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.time.Instant

/** Jenkins 빌드 → CI 빌드 매핑 (2026-11-24 실측 응답 모양) */
class JenkinsCiBuildAdapterTest {
    private val server = WireMockServer(options().dynamicPort())
    private lateinit var adapter: JenkinsCiBuildAdapter
    private val job = "/job/team-sample/job/sample-app/job/main"

    @BeforeEach
    fun start() {
        server.start()
        adapter = JenkinsCiBuildAdapter(ToolStubs.clients(server.baseUrl()), ToolStubs.props(server.baseUrl()))
        server.stubFor(get(urlPathEqualTo("$job/api/json")).willReturn(aResponse().withBody(BUILDS)))
        server.stubFor(get(urlPathEqualTo("$job/42/artifact/image.json")).willReturn(aResponse().withBody(IMAGE)))
        server.stubFor(get(urlPathEqualTo("$job/42/artifact/deploy.json")).willReturn(aResponse().withBody(DEPLOY)))
    }

    @AfterEach
    fun stop() = server.stop()

    @Test
    fun `소스 커밋은 라이브러리가 아닌 체크아웃이고, 이미지와 배포는 보관 파일에서 읽는다`() {
        val builds = adapter.recentBuilds(TenantId("team-sample"), AppName("sample-app"), 3)
        // 43: 진행 중이고 아직 앱 소스 체크아웃 전이라 소스 커밋을 알 수 없어 뺀다
        builds.map { it.number } shouldBe listOf(42L, 41L)
        val ok = builds[0]
        ok.sourceSha shouldBe CommitSha("073cde95230c47add83a1a9bf4d75fa1d0becb71")
        ok.result shouldBe BuildResult.SUCCESS
        ok.startedAt shouldBe Instant.ofEpochMilli(1795439398802)
        ok.finishedAt shouldBe Instant.ofEpochMilli(1795439398802 + 298224)
        ok.image shouldBe ImageInfo(ImageDigest("sha256:" + "2".repeat(64)), true)
        ok.deployment shouldBe CiDeployment(EnvironmentId("alpha"), CommitSha("0559a35c4c5f7e187a49c1c61a225fdc3412d3e3"))
        val failed = builds[1]
        failed.result shouldBe BuildResult.FAILURE
        failed.image.shouldBeNull()
        failed.deployment.shouldBeNull()
    }

    @Test
    fun `alsoPublish 빌드의 deploy json apps 는 함께 쓴 앱이고, 형식이 틀린 이름은 뺀다`() {
        server.stubFor(
            get(urlPathEqualTo("$job/42/artifact/deploy.json"))
                .willReturn(aResponse().withBody(DEPLOY.replace("}", ",\"apps\":[\"sample-app\",\"sample-worker\",\"Bad_Name\"]}"))),
        )
        val ok = adapter.recentBuilds(TenantId("team-sample"), AppName("sample-app"), 3)[0]
        ok.deployment?.apps shouldBe listOf(AppName("sample-app"), AppName("sample-worker"))
    }

    @Test
    fun `끝난 빌드의 보관 파일은 한 번만 읽는다`() {
        adapter.recentBuilds(TenantId("team-sample"), AppName("sample-app"), 3)
        adapter.recentBuilds(TenantId("team-sample"), AppName("sample-app"), 3)
        server.verify(1, getRequestedFor(urlPathEqualTo("$job/42/artifact/image.json")))
    }

    @Test
    fun `Job 이 없으면 빈 목록`() {
        server.stubFor(get(urlPathEqualTo("/job/team-sample/job/nope/job/main/api/json")).willReturn(aResponse().withStatus(404)))
        adapter.recentBuilds(TenantId("team-sample"), AppName("nope"), 3) shouldBe emptyList()
    }

    private companion object {
        val BUILDS =
            """
            {"builds":[
              {"number":43,"result":null,"inProgress":true,"timestamp":1795440000000,"duration":0,"artifacts":[],
               "actions":[{},{"lastBuiltRevision":{"SHA1":"ee9c25ff741aacc8c74a0e85821ef4995ef3cb85"},"remoteUrls":["${ToolStubs.LIBRARY}"]}]},
              {"number":42,"result":"SUCCESS","inProgress":false,"timestamp":1795439398802,"duration":298224,
               "artifacts":[{"relativePath":".telos/sbom/sbom.cdx.json"},{"relativePath":"deploy.json"},{"relativePath":"image.json"}],
               "actions":[{},{"lastBuiltRevision":{"SHA1":"ee9c25ff741aacc8c74a0e85821ef4995ef3cb85"},"remoteUrls":["${ToolStubs.LIBRARY}"]},
                 {"lastBuiltRevision":{"SHA1":"073cde95230c47add83a1a9bf4d75fa1d0becb71"},"remoteUrls":["git@github.com:o/telos-sample-app.git"]}]},
              {"number":41,"result":"FAILURE","inProgress":false,"timestamp":1795439163095,"duration":189581,"artifacts":[],
               "actions":[{"lastBuiltRevision":{"SHA1":"ee9c25ff741aacc8c74a0e85821ef4995ef3cb85"},"remoteUrls":["${ToolStubs.LIBRARY}"]},
                 {"lastBuiltRevision":{"SHA1":"027e7fd0fe671f4950cb5720e7895ef4cc6cb03a"},"remoteUrls":["git@github.com:o/telos-sample-app.git"]}]}
            ]}
            """.trimIndent()
        val IMAGE =
            """{"image":"harbor.telos.internal/team-sample/sample-app","tag":"main-1-073cde9","digest":"sha256:${"2".repeat(64)}",
               "sourceSha":"073cde95230c47add83a1a9bf4d75fa1d0becb71","pushed":true,"signed":true,"sbom":"cyclonedx"}"""
        const val DEPLOY =
            """{"env":"alpha","deployTag":"alpha-main-20261123131453","digest":"sha256:x","gitopsCommit":"0559a35c4c5f7e187a49c1c61a225fdc3412d3e3"}"""
    }
}
