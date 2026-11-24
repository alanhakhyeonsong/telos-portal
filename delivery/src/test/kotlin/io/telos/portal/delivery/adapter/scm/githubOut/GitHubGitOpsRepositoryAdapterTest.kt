package io.telos.portal.delivery.adapter.scm.githubOut

import com.github.tomakehurst.wiremock.WireMockServer
import com.github.tomakehurst.wiremock.client.WireMock.aResponse
import com.github.tomakehurst.wiremock.client.WireMock.get
import com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor
import com.github.tomakehurst.wiremock.client.WireMock.post
import com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo
import com.github.tomakehurst.wiremock.core.WireMockConfiguration.options
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import io.telos.portal.delivery.adapter.support.ToolStubs
import io.telos.portal.delivery.application.port.outbound.scm.DeployedImage
import io.telos.portal.delivery.domain.model.AppName
import io.telos.portal.delivery.domain.model.CommitSha
import io.telos.portal.delivery.domain.model.DeliveryScope
import io.telos.portal.delivery.domain.model.EnvironmentId
import io.telos.portal.delivery.domain.model.GitRepository
import io.telos.portal.delivery.domain.model.ImageDigest
import io.telos.portal.delivery.domain.model.TenantId
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/** GitOps 이미지 값 파일 읽기 (2026-11-24 실측: values-image.yaml 의 image.digest, trace.sourceSha) */
class GitHubGitOpsRepositoryAdapterTest {
    private val server = WireMockServer(options().dynamicPort())
    private val repo = GitRepository("o", "telos-gitops-team-sample")
    private val scope = DeliveryScope(TenantId("team-sample"), AppName("sample-app"), EnvironmentId("alpha"))
    private val revision = CommitSha("98bf2c1a5ad578ddd9bf289e4610ac128bfc6069")
    private val file = "/repos/o/telos-gitops-team-sample/contents/apps/sample-app/envs/alpha/values-image.yaml"

    @BeforeEach
    fun start() {
        server.start()
        server.stubFor(
            get(urlPathEqualTo("/repos/o/telos-gitops-team-sample/installation")).willReturn(aResponse().withBody("""{"id":77}""")),
        )
        server.stubFor(
            post(urlPathEqualTo("/app/installations/77/access_tokens"))
                .willReturn(aResponse().withStatus(201).withBody("""{"token":"ghs_x","expires_at":"2099-01-01T00:00:00Z"}""")),
        )
    }

    @AfterEach
    fun stop() = server.stop()

    @Test
    fun `리비전의 values-image 에서 소스 커밋과 digest 를 읽고 같은 리비전은 다시 읽지 않는다`() {
        server.stubFor(get(urlPathEqualTo(file)).willReturn(aResponse().withBody(VALUES)))
        val adapter = GitHubGitOpsRepositoryAdapter(ToolStubs.clients(server.baseUrl()))
        val expected =
            DeployedImage(
                CommitSha("027e7fd0fe671f4950cb5720e7895ef4cc6cb03a"),
                ImageDigest("sha256:ab30c65d2aceb2de52d8a9824e4e3525d9fe79baeaa4b6965fbab1b6d07e68dc"),
            )
        adapter.deployedImage(repo, scope, revision) shouldBe expected
        adapter.deployedImage(repo, scope, revision) shouldBe expected
        server.verify(1, getRequestedFor(urlPathEqualTo(file)))
        server.verify(1, getRequestedFor(urlPathEqualTo("/repos/o/telos-gitops-team-sample/installation")))
    }

    @Test
    fun `파일이 없거나 trace 가 없으면 null`() {
        server.stubFor(get(urlPathEqualTo(file)).willReturn(aResponse().withStatus(404)))
        GitHubGitOpsRepositoryAdapter(ToolStubs.clients(server.baseUrl())).deployedImage(repo, scope, revision).shouldBeNull()
        server.stubFor(get(urlPathEqualTo(file)).willReturn(aResponse().withBody("image:\n  tag: x\n")))
        GitHubGitOpsRepositoryAdapter(ToolStubs.clients(server.baseUrl())).deployedImage(repo, scope, revision).shouldBeNull()
    }

    @Test
    fun `리비전이 커밋을 포함하는지는 compare status 로 보고 결과를 기억한다`() {
        val adapter = GitHubGitOpsRepositoryAdapter(ToolStubs.clients(server.baseUrl()))
        val head = CommitSha("5807d2050476cc003aa142cb93abb54ab4616595")
        val applied = CommitSha("0559a35c4c5f7e187a49c1c61a225fdc3412d3e3")
        val missing = CommitSha("0".repeat(40))
        compare(applied, head, """{"status":"ahead","ahead_by":2,"behind_by":0}""")
        compare(head, applied, """{"status":"behind","ahead_by":0,"behind_by":2}""")
        compare(head, head, """{"status":"identical","ahead_by":0,"behind_by":0}""")
        server.stubFor(get(urlPathEqualTo(comparePath(missing, head))).willReturn(aResponse().withStatus(404)))
        adapter.includes(repo, head, applied) shouldBe true
        adapter.includes(repo, head, applied) shouldBe true
        adapter.includes(repo, applied, head) shouldBe false
        adapter.includes(repo, head, head) shouldBe true
        adapter.includes(repo, head, missing) shouldBe false
        server.verify(1, getRequestedFor(urlPathEqualTo(comparePath(applied, head))))
    }

    private fun comparePath(
        base: CommitSha,
        head: CommitSha,
    ) = "/repos/o/telos-gitops-team-sample/compare/$base...$head"

    private fun compare(
        base: CommitSha,
        head: CommitSha,
        body: String,
    ) = server.stubFor(get(urlPathEqualTo(comparePath(base, head))).willReturn(aResponse().withBody(body)))

    private companion object {
        val VALUES =
            """
            # 게시·승격 단계만 쓴다 (design.md §4.4.1, ADR 0013). 사람이 고치지 않는다.
            image:
              repository: harbor.telos.internal/team-sample/sample-app
              tag: alpha-main-20261123130540
              digest: sha256:ab30c65d2aceb2de52d8a9824e4e3525d9fe79baeaa4b6965fbab1b6d07e68dc
            trace:
              sourceSha: 027e7fd0fe671f4950cb5720e7895ef4cc6cb03a
              buildTag: main-20261123125734-027e7fd
              buildId: "jenkins-team-sample-sample-app-main-40"
            """.trimIndent()
    }
}
