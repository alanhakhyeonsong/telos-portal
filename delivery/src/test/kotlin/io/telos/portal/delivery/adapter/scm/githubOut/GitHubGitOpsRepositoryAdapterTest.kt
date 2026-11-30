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
import io.telos.portal.delivery.application.port.outbound.scm.StrategyFile
import io.telos.portal.delivery.application.service.support.StrategyFiles
import io.telos.portal.delivery.domain.model.AppName
import io.telos.portal.delivery.domain.model.CommitSha
import io.telos.portal.delivery.domain.model.DeliveryScope
import io.telos.portal.delivery.domain.model.DeliveryStrategy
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
    fun `리비전의 values-image 에서 소스 커밋, digest, 빌드 ID 를 읽고 같은 리비전은 다시 읽지 않는다`() {
        server.stubFor(get(urlPathEqualTo(file)).willReturn(aResponse().withBody(VALUES)))
        val adapter = GitHubGitOpsRepositoryAdapter(ToolStubs.clients(server.baseUrl()))
        val expected =
            DeployedImage(
                CommitSha("027e7fd0fe671f4950cb5720e7895ef4cc6cb03a"),
                ImageDigest("sha256:ab30c65d2aceb2de52d8a9824e4e3525d9fe79baeaa4b6965fbab1b6d07e68dc"),
                "jenkins-team-sample-sample-app-main-40",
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

    @Test
    fun `롤백 커밋은 기본 브랜치 파일 sha 로 PUT 하고, PR 은 브랜치를 만든 뒤 그 브랜치에 커밋한다`() {
        val file = "/repos/o/telos-gitops-team-sample/contents/apps/sample-app/envs/alpha/values-image.yaml"
        server.stubFor(
            get(
                urlPathEqualTo(file),
            ).withQueryParam(
                "ref",
                com.github.tomakehurst.wiremock.client.WireMock
                    .equalTo("main"),
            ).willReturn(aResponse().withBody("""{"sha":"blob-main"}""")),
        )
        server.stubFor(
            get(urlPathEqualTo(file))
                .withQueryParam(
                    "ref",
                    com.github.tomakehurst.wiremock.client.WireMock
                        .equalTo("telos/rollback/x"),
                ).willReturn(aResponse().withBody("""{"sha":"blob-branch"}""")),
        )
        server.stubFor(
            com.github.tomakehurst.wiremock.client.WireMock
                .put(urlPathEqualTo(file))
                .willReturn(aResponse().withBody("""{"commit":{"sha":"${"c".repeat(40)}"}}""")),
        )
        server.stubFor(
            get(
                urlPathEqualTo("/repos/o/telos-gitops-team-sample/git/ref/heads/main"),
            ).willReturn(aResponse().withBody("""{"object":{"sha":"head"}}""")),
        )
        server.stubFor(
            post(urlPathEqualTo("/repos/o/telos-gitops-team-sample/git/refs")).willReturn(aResponse().withStatus(201).withBody("{}")),
        )
        server.stubFor(
            post(
                urlPathEqualTo("/repos/o/telos-gitops-team-sample/pulls"),
            ).willReturn(aResponse().withStatus(201).withBody("""{"html_url":"https://github.com/o/r/pull/7"}""")),
        )
        val adapter = GitHubGitOpsRepositoryAdapter(ToolStubs.clients(server.baseUrl()))
        adapter.commitImageFile(repo, scope, "image: {}\n", "rollback").value shouldBe "c".repeat(40)
        server.verify(
            com.github.tomakehurst.wiremock.client.WireMock
                .putRequestedFor(urlPathEqualTo(file))
                .withRequestBody(
                    com.github.tomakehurst.wiremock.client.WireMock.matchingJsonPath(
                        "$.sha",
                        com.github.tomakehurst.wiremock.client.WireMock
                            .equalTo("blob-main"),
                    ),
                ),
        )
        adapter.proposeImageFile(repo, scope, "telos/rollback/x", "image: {}\n", "t", "b") shouldBe "https://github.com/o/r/pull/7"
        server.verify(
            com.github.tomakehurst.wiremock.client.WireMock
                .putRequestedFor(urlPathEqualTo(file))
                .withRequestBody(
                    com.github.tomakehurst.wiremock.client.WireMock.matchingJsonPath(
                        "$.branch",
                        com.github.tomakehurst.wiremock.client.WireMock
                            .equalTo("telos/rollback/x"),
                    ),
                ),
        )
    }

    @Test
    fun `앱 정의 여부는 main 의 app yaml 이고, 연결 PR 은 커밋 하나의 새 브랜치에서 main 으로 연다`() {
        val base = "/repos/o/telos-gitops-team-sample"
        server.stubFor(get(urlPathEqualTo("$base/contents/apps/web/app.yaml")).willReturn(aResponse().withBody("""{"sha":"s1"}""")))
        server.stubFor(get(urlPathEqualTo("$base/contents/apps/new/app.yaml")).willReturn(aResponse().withStatus(404)))
        server.stubFor(
            get(urlPathEqualTo("$base/git/ref/heads/main")).willReturn(aResponse().withBody("""{"object":{"sha":"5807d20"}}""")),
        )
        server.stubFor(get(urlPathEqualTo("$base/git/commits/5807d20")).willReturn(aResponse().withBody("""{"tree":{"sha":"t0"}}""")))
        server.stubFor(post(urlPathEqualTo("$base/git/trees")).willReturn(aResponse().withStatus(201).withBody("""{"sha":"t1"}""")))
        server.stubFor(post(urlPathEqualTo("$base/git/commits")).willReturn(aResponse().withStatus(201).withBody("""{"sha":"c1"}""")))
        server.stubFor(post(urlPathEqualTo("$base/git/refs")).willReturn(aResponse().withStatus(201).withBody("{}")))
        server.stubFor(
            post(
                urlPathEqualTo("$base/pulls"),
            ).willReturn(aResponse().withStatus(201).withBody("""{"html_url":"https://github.com/o/r/pull/8"}""")),
        )
        val adapter = GitHubGitOpsRepositoryAdapter(ToolStubs.clients(server.baseUrl()))
        adapter.appDefined(repo, AppName("web")) shouldBe true
        adapter.appDefined(repo, AppName("new")) shouldBe false
        adapter.propose(repo, "telos/connect/new", mapOf("apps/new/app.yaml" to "a: 1\n"), "t", "b") shouldBe
            "https://github.com/o/r/pull/8"
        server.verify(
            com.github.tomakehurst.wiremock.client.WireMock
                .postRequestedFor(urlPathEqualTo("$base/git/refs"))
                .withRequestBody(
                    com.github.tomakehurst.wiremock.client.WireMock
                        .equalToJson("""{"ref":"refs/heads/telos/connect/new","sha":"c1"}"""),
                ),
        )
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

    private val strategyPath = "/repos/o/telos-gitops-team-sample/contents/apps/sample-app/values-strategy.yaml"

    @Test
    fun `전략 파일을 읽고 1단계 시각 주석을 함께 읽는다 (StrategyFiles 가 쓴 모양 그대로), 없으면 null`() {
        val written =
            StrategyFiles.render(StrategyFiles.detach(DeliveryStrategy.CANARY, java.time.Instant.parse("2026-11-30T03:00:00Z")))
        server.stubFor(
            get(urlPathEqualTo(strategyPath))
                .withQueryParam(
                    "ref",
                    com.github.tomakehurst.wiremock.client.WireMock
                        .equalTo("main"),
                ).willReturn(aResponse().withBody(written)),
        )
        val adapter = GitHubGitOpsRepositoryAdapter(ToolStubs.clients(server.baseUrl()))
        adapter.strategyFile(repo, scope.app, "main") shouldBe
            StrategyFile("Canary", null, null, true, java.time.Instant.parse("2026-11-30T03:00:00Z"))
        server.stubFor(
            get(urlPathEqualTo(strategyPath))
                .withQueryParam(
                    "ref",
                    com.github.tomakehurst.wiremock.client.WireMock
                        .equalTo("abc"),
                ).willReturn(aResponse().withStatus(404)),
        )
        adapter.strategyFile(repo, scope.app, "abc").shouldBeNull()
    }

    @Test
    fun `app yaml 의 chart version 을 읽는다, 파일이 없으면 null`() {
        val path = "/repos/o/telos-gitops-team-sample/contents/apps/sample-app/app.yaml"
        server.stubFor(get(urlPathEqualTo(path)).willReturn(aResponse().withBody("chart:\n  version: 0.10.0\nautoDeploy: true\n")))
        val adapter = GitHubGitOpsRepositoryAdapter(ToolStubs.clients(server.baseUrl()))
        adapter.chartVersion(repo, scope.app) shouldBe "0.10.0"
        server.stubFor(get(urlPathEqualTo(path)).willReturn(aResponse().withStatus(404)))
        adapter.chartVersion(repo, scope.app).shouldBeNull()
    }

    @Test
    fun `values yaml 의 workload type 을 읽는다, 키가 없으면 null`() {
        val path = "/repos/o/telos-gitops-team-sample/contents/apps/sample-app/values.yaml"
        server.stubFor(get(urlPathEqualTo(path)).willReturn(aResponse().withBody("workload:\n  type: worker\n")))
        val adapter = GitHubGitOpsRepositoryAdapter(ToolStubs.clients(server.baseUrl()))
        adapter.workloadType(repo, scope.app) shouldBe "worker"
        server.stubFor(get(urlPathEqualTo(path)).willReturn(aResponse().withBody("containerPort: 8080\n")))
        adapter.workloadType(repo, scope.app).shouldBeNull()
    }

    @Test
    fun `전략 파일이 없으면 sha 없이 새로 만들고 커밋 SHA 를 준다`() {
        server.stubFor(get(urlPathEqualTo(strategyPath)).willReturn(aResponse().withStatus(404)))
        server.stubFor(
            com.github.tomakehurst.wiremock.client.WireMock
                .put(urlPathEqualTo(strategyPath))
                .withRequestBody(
                    com.github.tomakehurst.wiremock.client.WireMock
                        .notContaining("\"sha\""),
                ).willReturn(aResponse().withStatus(201).withBody("""{"commit":{"sha":"${"c".repeat(40)}"}}""")),
        )
        GitHubGitOpsRepositoryAdapter(ToolStubs.clients(server.baseUrl()))
            .commitStrategyFile(repo, scope.app, "workload:\n  strategy: Canary\n", "m") shouldBe CommitSha("c".repeat(40))
    }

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
