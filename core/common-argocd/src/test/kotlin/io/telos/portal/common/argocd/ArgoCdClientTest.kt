package io.telos.portal.common.argocd

import com.github.tomakehurst.wiremock.WireMockServer
import com.github.tomakehurst.wiremock.client.WireMock.aResponse
import com.github.tomakehurst.wiremock.client.WireMock.equalTo
import com.github.tomakehurst.wiremock.client.WireMock.get
import com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor
import com.github.tomakehurst.wiremock.client.WireMock.post
import com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor
import com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo
import com.github.tomakehurst.wiremock.core.WireMockConfiguration.options
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.booleans.shouldBeFalse
import io.kotest.matchers.booleans.shouldBeTrue
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import io.telos.portal.common.http.ToolApiException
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

    private val rollout = ArgoResourceRef("argoproj.io", "v1alpha1", "Rollout", "app-team-sample-web", "web")

    @Test
    fun `Application 의 관리 리소스 목록을 status resources 에서 읽는다 (코어 그룹은 빈 문자열)`() {
        server.stubFor(
            get(urlPathEqualTo("/api/v1/applications/a")).willReturn(
                aResponse().withBody(
                    """{"metadata":{"name":"a","labels":{}},"spec":{"source":{"repoURL":"x"}},
                       "status":{"resources":[{"group":"argoproj.io","version":"v1alpha1","kind":"Rollout","namespace":"ns","name":"web"},
                       {"version":"v1","kind":"Service","namespace":"ns","name":"web"},{"kind":"Broken"}]}}""",
                ),
            ),
        )
        client.application("a")!!.resources shouldBe
            listOf(
                ArgoResourceRef("argoproj.io", "v1alpha1", "Rollout", "ns", "web"),
                ArgoResourceRef("", "v1", "Service", "ns", "web"),
            )
    }

    @Test
    fun `리소스 live manifest 는 JSON 문자열 manifest 를 읽어 주고, 403 과 404 는 null 이다`() {
        server.stubFor(
            get(urlPathEqualTo("/api/v1/applications/team-sample-web-alpha/resource"))
                .withHeader("Authorization", equalTo("Bearer tok"))
                .withQueryParam("namespace", equalTo("app-team-sample-web"))
                .withQueryParam("resourceName", equalTo("web"))
                .withQueryParam("version", equalTo("v1alpha1"))
                .withQueryParam("kind", equalTo("Rollout"))
                .withQueryParam("group", equalTo("argoproj.io"))
                .willReturn(aResponse().withBody("""{"manifest":"{\"kind\":\"Rollout\",\"status\":{\"phase\":\"Paused\"}}"}""")),
        )
        server.stubFor(get(urlPathEqualTo("/api/v1/applications/denied/resource")).willReturn(aResponse().withStatus(403)))
        server.stubFor(get(urlPathEqualTo("/api/v1/applications/gone/resource")).willReturn(aResponse().withStatus(404)))
        client
            .resource("team-sample-web-alpha", rollout)!!
            .path("status")
            .path("phase")
            .asString() shouldBe "Paused"
        client.resource("denied", rollout).shouldBeNull()
        client.resource("gone", rollout).shouldBeNull()
    }

    @Test
    fun `리소스 액션은 액션 이름 JSON 문자열을 보내고, 권한 밖(403)과 없음(404)은 false 다`() {
        server.stubFor(
            post(urlPathEqualTo("/api/v1/applications/team-sample-web-alpha/resource/actions")).willReturn(aResponse().withBody("{}")),
        )
        server.stubFor(post(urlPathEqualTo("/api/v1/applications/denied/resource/actions")).willReturn(aResponse().withStatus(403)))
        server.stubFor(post(urlPathEqualTo("/api/v1/applications/gone/resource/actions")).willReturn(aResponse().withStatus(404)))
        client.runResourceAction("team-sample-web-alpha", rollout, "promote-full").shouldBeTrue()
        server.verify(
            postRequestedFor(urlPathEqualTo("/api/v1/applications/team-sample-web-alpha/resource/actions"))
                .withQueryParam("kind", equalTo("Rollout"))
                .withQueryParam("resourceName", equalTo("web"))
                .withQueryParam("namespace", equalTo("app-team-sample-web"))
                .withRequestBody(equalTo("\"promote-full\"")),
        )
        client.runResourceAction("denied", rollout, "resume").shouldBeFalse()
        client.runResourceAction("gone", rollout, "abort").shouldBeFalse()
    }

    @Test
    fun `아직 만들지 않은 리소스(400 not found as part of application)는 없음으로 보고, 그 밖의 400 은 실패다`() {
        // 2026-11-30 실측: 롤링 → 블루그린 커밋 직후 Rollout 이 원하는 상태에만 있을 때 Argo CD 응답
        val notPart =
            """{"error":"Rollout argoproj.io sample-app not found as part of application team-sample-sample-app-alpha-kr1",""" +
                """"code":3,"message":"Rollout argoproj.io sample-app not found as part of application team-sample-sample-app-alpha-kr1"}"""
        server.stubFor(
            get(urlPathEqualTo("/api/v1/applications/pending/resource")).willReturn(aResponse().withStatus(400).withBody(notPart)),
        )
        server.stubFor(
            post(urlPathEqualTo("/api/v1/applications/pending/resource/actions")).willReturn(aResponse().withStatus(400).withBody(notPart)),
        )
        server.stubFor(
            get(urlPathEqualTo("/api/v1/applications/bad/resource"))
                .willReturn(aResponse().withStatus(400).withBody("""{"error":"invalid group","code":3}""")),
        )
        client.resource("pending", rollout).shouldBeNull()
        client.runResourceAction("pending", rollout, "resume").shouldBeFalse()
        shouldThrow<ToolApiException> { client.resource("bad", rollout) }.status shouldBe 400
    }

    @Test
    fun `refresh 는 refresh 쿼리로 Application 을 읽고, 권한 밖(403)과 없음(404)은 false 다`() {
        server.stubFor(get(urlPathEqualTo("/api/v1/applications/team-sample-web-alpha")).willReturn(aResponse().withBody(ONE)))
        server.stubFor(get(urlPathEqualTo("/api/v1/applications/denied")).willReturn(aResponse().withStatus(403)))
        server.stubFor(get(urlPathEqualTo("/api/v1/applications/gone")).willReturn(aResponse().withStatus(404)))
        client.refresh("team-sample-web-alpha", hard = true).shouldBeTrue()
        server.verify(
            getRequestedFor(urlPathEqualTo("/api/v1/applications/team-sample-web-alpha"))
                .withHeader("Authorization", equalTo("Bearer tok"))
                .withQueryParam("refresh", equalTo("hard")),
        )
        client.refresh("team-sample-web-alpha", hard = false).shouldBeTrue()
        server.verify(
            getRequestedFor(urlPathEqualTo("/api/v1/applications/team-sample-web-alpha"))
                .withQueryParam("refresh", equalTo("normal")),
        )
        client.refresh("denied", hard = true).shouldBeFalse()
        client.refresh("gone", hard = true).shouldBeFalse()
    }

    @Test
    fun `refresh 가 403·404 밖으로 실패하면 ToolApiException 이다`() {
        server.stubFor(get(urlPathEqualTo("/api/v1/applications/broken")).willReturn(aResponse().withStatus(500)))
        shouldThrow<ToolApiException> { client.refresh("broken", hard = true) }
    }

    @Test
    fun `액션 이름이 허용 문자가 아니면 보내지 않는다`() {
        shouldThrow<IllegalArgumentException> { client.runResourceAction("a", rollout, "resume\"; x") }
    }
}
