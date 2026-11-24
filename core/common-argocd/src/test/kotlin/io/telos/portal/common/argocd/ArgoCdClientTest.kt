package io.telos.portal.common.argocd

import com.github.tomakehurst.wiremock.WireMockServer
import com.github.tomakehurst.wiremock.client.WireMock.aResponse
import com.github.tomakehurst.wiremock.client.WireMock.equalTo
import com.github.tomakehurst.wiremock.client.WireMock.get
import com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo
import com.github.tomakehurst.wiremock.core.WireMockConfiguration.options
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.time.Instant

/** Argo CD REST 계약 (2026-11-24 실측 응답 모양, 다중 소스 표준 앱 차트 Application) */
class ArgoCdClientTest {
    private val server = WireMockServer(options().dynamicPort())
    private lateinit var client: ArgoCdClient

    @BeforeEach
    fun start() {
        server.start()
        client = ArgoCdClient(server.baseUrl()) { "tok" }
    }

    @AfterEach
    fun stop() = server.stop()

    @Test
    fun `라벨 선택자로 Application 을 읽고 소스와 리비전을 같은 순서로 준다`() {
        server.stubFor(
            get(urlPathEqualTo("/api/v1/applications"))
                .withHeader("Authorization", equalTo("Bearer tok"))
                .withQueryParam("selector", equalTo("telos.io/tenant"))
                .willReturn(aResponse().withBody(APPS)),
        )
        val apps = client.applications("telos.io/tenant")
        apps.size shouldBe 2
        val a = apps[0]
        a.name shouldBe "team-sample-sample-app-alpha"
        a.labels["telos.io/cluster-id"] shouldBe "alpha"
        a.sources.map { it.ref } shouldBe listOf(null, "values")
        a.sources[1].repoUrl shouldBe "git@github.com:o/telos-gitops-team-sample.git"
        a.syncStatus shouldBe "Synced"
        a.syncRevisions shouldBe listOf("0.1.0", "5807d2050476cc003aa142cb93abb54ab4616595")
        a.healthStatus shouldBe "Healthy"
        a.operationPhase shouldBe "Succeeded"
        a.reconciledAt shouldBe Instant.parse("2026-11-24T05:38:38Z")
        apps[1].operationPhase.shouldBeNull()
        apps[1].syncRevisions shouldBe listOf("abc")
    }

    @Test
    fun `맞는 Application 이 없으면 items 가 null 이어도 빈 목록이다`() {
        server.stubFor(get(urlPathEqualTo("/api/v1/applications")).willReturn(aResponse().withBody("""{"metadata":{},"items":null}""")))
        client.applications("telos.io/tenant") shouldBe emptyList()
    }

    @Test
    fun `이름으로 하나를 읽고, 없는 이름(403 permission denied)과 404 는 null 이다`() {
        server.stubFor(
            get(urlPathEqualTo("/api/v1/applications/team-sample-sample-app-alpha"))
                .willReturn(aResponse().withBody(ONE)),
        )
        server.stubFor(
            get(urlPathEqualTo("/api/v1/applications/no-such-app"))
                .willReturn(
                    aResponse().withStatus(403).withBody("""{"error":"permission denied","code":7,"message":"permission denied"}"""),
                ),
        )
        server.stubFor(get(urlPathEqualTo("/api/v1/applications/gone")).willReturn(aResponse().withStatus(404)))
        client.application("team-sample-sample-app-alpha")!!.syncStatus shouldBe "Synced"
        client.application("no-such-app").shouldBeNull()
        client.application("gone").shouldBeNull()
    }

    private companion object {
        val ONE =
            """
            {"metadata":{"name":"team-sample-sample-app-alpha","labels":{"telos.io/tenant":"team-sample"}},
             "spec":{"sources":[{"repoURL":"git@github.com:o/telos-gitops-team-sample.git","ref":"values"}]},
             "status":{"sync":{"status":"Synced","revisions":["5807d2050476cc003aa142cb93abb54ab4616595"]},"health":{"status":"Healthy"}}}
            """.trimIndent()

        val APPS =
            """
            {"items":[
              {"metadata":{"name":"team-sample-sample-app-alpha","namespace":"telos-argocd",
                 "labels":{"telos.io/app":"sample-app","telos.io/cluster-id":"alpha","telos.io/tenant":"team-sample"}},
               "spec":{"project":"tenant-team-sample","sources":[
                 {"repoURL":"harbor.telos.internal/telos-charts","chart":"telos-app","targetRevision":"0.1.0"},
                 {"repoURL":"git@github.com:o/telos-gitops-team-sample.git","targetRevision":"main","ref":"values"}]},
               "status":{"sync":{"status":"Synced","revisions":["0.1.0","5807d2050476cc003aa142cb93abb54ab4616595"]},
                 "health":{"status":"Healthy","lastTransitionTime":"2026-11-24T03:36:20Z"},"reconciledAt":"2026-11-24T05:38:38Z",
                 "operationState":{"phase":"Succeeded","finishedAt":"2026-11-23T13:17:32Z"}}},
              {"metadata":{"name":"single","labels":{}},
               "spec":{"source":{"repoURL":"git@github.com:o/x.git","path":"p"}},
               "status":{"sync":{"status":"OutOfSync","revision":"abc"},"health":{"status":"Missing"}}}
            ]}
            """.trimIndent()
    }

    @Test
    fun `AppProject 의 소스 저장소와 대상 클러스터 이름을 주고, 없거나 권한 밖이면 null`() {
        server.stubFor(
            get(urlPathEqualTo("/api/v1/projects/tenant-team-sample")).willReturn(
                aResponse().withBody(
                    """{"metadata":{"name":"tenant-team-sample"},"spec":{"sourceRepos":["git@github.com:o/telos-gitops-team-sample.git",
                       "harbor.telos.internal/telos-charts"],"destinations":[{"name":"alpha","namespace":"app-team-sample-*"},
                       {"server":"https://kubernetes.default.svc","namespace":"x"}]}}""",
                ),
            ),
        )
        server.stubFor(get(urlPathEqualTo("/api/v1/projects/tenant-nope")).willReturn(aResponse().withStatus(403)))
        val p = client.project("tenant-team-sample")!!
        p.sourceRepos shouldBe listOf("git@github.com:o/telos-gitops-team-sample.git", "harbor.telos.internal/telos-charts")
        p.destinationNames shouldBe listOf("alpha")
        client.project("tenant-nope").shouldBeNull()
    }

    @Test
    fun `AppProject 목록은 이름이 있는 항목만 주고, items 가 null 이면 빈 목록이다`() {
        server.stubFor(
            get(urlPathEqualTo("/api/v1/projects")).willReturn(
                aResponse().withBody(
                    """{"metadata":{},"items":[{"metadata":{"name":"platform-mgmt"},"spec":{"sourceRepos":["*"]}},
                       {"metadata":{"name":"tenant-team-sample"},"spec":{"sourceRepos":["git@github.com:o/g.git"],
                       "destinations":[{"name":"alpha","namespace":"app-team-sample-*"}]}},{"metadata":{}}]}""",
                ),
            ),
        )
        val ps = client.projects()
        ps.map { it.name } shouldBe listOf("platform-mgmt", "tenant-team-sample")
        ps[1].destinationNames shouldBe listOf("alpha")
        server.resetAll()
        server.stubFor(get(urlPathEqualTo("/api/v1/projects")).willReturn(aResponse().withBody("""{"metadata":{},"items":null}""")))
        client.projects() shouldBe emptyList()
    }
}
