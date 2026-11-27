package io.telos.portal.delivery.adapter.cd.argocdOut

import com.github.tomakehurst.wiremock.WireMockServer
import com.github.tomakehurst.wiremock.client.WireMock.aResponse
import com.github.tomakehurst.wiremock.client.WireMock.equalTo
import com.github.tomakehurst.wiremock.client.WireMock.get
import com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo
import com.github.tomakehurst.wiremock.core.WireMockConfiguration.options
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import io.telos.portal.delivery.adapter.support.ToolStubs
import io.telos.portal.delivery.domain.model.AppName
import io.telos.portal.delivery.domain.model.CommitSha
import io.telos.portal.delivery.domain.model.DeliveryScope
import io.telos.portal.delivery.domain.model.EnvironmentId
import io.telos.portal.delivery.domain.model.GitRepository
import io.telos.portal.delivery.domain.model.HealthStatus
import io.telos.portal.delivery.domain.model.SyncStatus
import io.telos.portal.delivery.domain.model.TenantId
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.time.Instant

/** Argo CD Application → 앱 동기화 상태 (2026-11-24 실측 응답 모양) */
class ArgoCdSyncStateAdapterTest {
    private val server = WireMockServer(options().dynamicPort())

    @BeforeEach
    fun start() = server.start()

    @AfterEach
    fun stop() = server.stop()

    @Test
    fun `라벨에서 범위를, values 소스 자리에서 리비전을 읽고 형식이 틀린 Application 은 뺀다`() {
        server.stubFor(get(urlPathEqualTo("/api/v1/applications")).willReturn(aResponse().withBody(APPS)))
        val states = ArgoCdSyncStateAdapter(ToolStubs.clients(server.baseUrl())).applications()
        states.size shouldBe 2
        val s = states[0]
        s.scope shouldBe DeliveryScope(TenantId("team-sample"), AppName("sample-app"), EnvironmentId("alpha"))
        s.repository shouldBe GitRepository("o", "telos-gitops-team-sample")
        s.revision shouldBe CommitSha("5807d2050476cc003aa142cb93abb54ab4616595")
        s.sync shouldBe SyncStatus.SYNCED
        s.health shouldBe HealthStatus.HEALTHY
        s.operationFailed shouldBe false
        s.observedAt shouldBe Instant.parse("2026-11-24T05:38:38Z")
        val failed = states[1]
        failed.repository shouldBe GitRepository("o", "telos-gitops-team-prove")
        failed.sync shouldBe SyncStatus.OUT_OF_SYNC
        failed.health shouldBe HealthStatus.UNKNOWN
        failed.operationFailed shouldBe true
        s.deployEnv shouldBe true
        // 라벨이 없으면 null (판정은 설정 기본값)
        failed.deployEnv shouldBe null
    }

    @Test
    fun `동기화 리비전이 없는 Application 은 배포 전(revision null)으로 포함하고, 저장소 URL 이 틀리면 여전히 뺀다`() {
        server.stubFor(get(urlPathEqualTo("/api/v1/applications")).willReturn(aResponse().withBody(BEFORE_FIRST_SYNC)))
        val states = ArgoCdSyncStateAdapter(ToolStubs.clients(server.baseUrl())).applications()
        states.map { it.scope.app } shouldBe listOf(AppName("gopher-api"), AppName("sample-app"))
        val pending = states[0]
        pending.scope shouldBe DeliveryScope(TenantId("team-gopher"), AppName("gopher-api"), EnvironmentId("alpha"))
        pending.repository shouldBe GitRepository("o", "telos-gitops-team-gopher")
        pending.revision.shouldBeNull()
        pending.sync shouldBe SyncStatus.UNKNOWN
        pending.deployEnv shouldBe true
        // 대조군: 리비전이 있으면 그대로 읽는다
        states[1].revision shouldBe CommitSha("5807d2050476cc003aa142cb93abb54ab4616595")
    }

    @Test
    fun `범위는 세 라벨 선택자로, 이름은 단건 조회로 찾는다`() {
        val single = "{\"items\":[$APPS_FIRST]}"
        server.stubFor(
            get(urlPathEqualTo("/api/v1/applications"))
                .withQueryParam("selector", equalTo("telos.io/tenant=team-sample,telos.io/app=sample-app,telos.io/cluster-id=alpha"))
                .willReturn(aResponse().withBody(single)),
        )
        server.stubFor(
            get(urlPathEqualTo("/api/v1/applications/team-sample-sample-app-alpha")).willReturn(aResponse().withBody(APPS_FIRST)),
        )
        server.stubFor(get(urlPathEqualTo("/api/v1/applications/nope")).willReturn(aResponse().withStatus(403)))
        val adapter = ArgoCdSyncStateAdapter(ToolStubs.clients(server.baseUrl()))
        val scope = DeliveryScope(TenantId("team-sample"), AppName("sample-app"), EnvironmentId("alpha"))
        adapter.application(scope)!!.revision shouldBe CommitSha("5807d2050476cc003aa142cb93abb54ab4616595")
        adapter.application("team-sample-sample-app-alpha")!!.scope shouldBe scope
        adapter.application("nope") shouldBe null
    }

    @Test
    fun `팀·앱의 모든 환경은 두 라벨 선택자로 찾는다`() {
        server.stubFor(
            get(urlPathEqualTo("/api/v1/applications"))
                .withQueryParam("selector", equalTo("telos.io/tenant=team-sample,telos.io/app=sample-app"))
                .willReturn(aResponse().withBody("{\"items\":[$APPS_FIRST]}")),
        )
        val states =
            ArgoCdSyncStateAdapter(
                ToolStubs.clients(server.baseUrl()),
            ).applications(TenantId("team-sample"), AppName("sample-app"))
        states.map { it.scope.environment } shouldBe listOf(EnvironmentId("alpha"))
    }

    private companion object {
        fun app(
            name: String,
            tenant: String,
            app: String,
            repo: String,
            revision: String,
            sync: String,
            health: String,
            phase: String,
            extraLabels: String = "",
        ) = """
            {"metadata":{"name":"$name","labels":{$extraLabels"telos.io/app":"$app","telos.io/cluster-id":"alpha","telos.io/tenant":"$tenant"}},
             "spec":{"sources":[{"repoURL":"harbor.telos.internal/telos-charts","chart":"telos-app","targetRevision":"0.1.0"},
               {"repoURL":"$repo","targetRevision":"main","ref":"values"}]},
             "status":{"sync":{"status":"$sync","revisions":["0.1.0","$revision"]},"health":{"status":"$health"},
               "reconciledAt":"2026-11-24T05:38:38Z","operationState":{"phase":"$phase"}}}
            """.trimIndent()

        /** 첫 빌드 전(2026-11-28 실측 모양): values-image 가 없어 비교에 실패해 status.sync 에 revisions 가 없다 */
        fun beforeFirstSync(
            name: String,
            repo: String,
        ) = """
            {"metadata":{"name":"$name","labels":{"telos.io/deploy-env":"true","telos.io/app":"gopher-api","telos.io/cluster-id":"alpha","telos.io/tenant":"team-gopher"}},
             "spec":{"sources":[{"repoURL":"harbor.telos.internal/telos-charts","chart":"telos-app","targetRevision":"0.1.0"},
               {"repoURL":"$repo","targetRevision":"main","ref":"values"}]},
             "status":{"sync":{"status":"Unknown"},"health":{"status":"Healthy"},"reconciledAt":"2026-11-28T01:00:00Z"}}
            """.trimIndent()

        val APPS_FIRST =
            app(
                "team-sample-sample-app-alpha",
                "team-sample",
                "sample-app",
                "git@github.com:o/telos-gitops-team-sample.git",
                "5807d2050476cc003aa142cb93abb54ab4616595",
                "Synced",
                "Healthy",
                "Succeeded",
            )

        val APPS =
            "{\"items\":[" +
                listOf(
                    app(
                        "team-sample-sample-app-alpha",
                        "team-sample",
                        "sample-app",
                        "git@github.com:o/telos-gitops-team-sample.git",
                        "5807d2050476cc003aa142cb93abb54ab4616595",
                        "Synced",
                        "Healthy",
                        "Succeeded",
                        extraLabels = "\"telos.io/deploy-env\":\"true\",",
                    ),
                    app(
                        "team-prove-prove-app-alpha",
                        "team-prove",
                        "prove-app",
                        "https://github.com/o/telos-gitops-team-prove",
                        "339fdead126101ae5d5109c35a67027895e88d85",
                        "OutOfSync",
                        "Weird",
                        "Failed",
                    ),
                    app(
                        "bad-label",
                        "Team_Bad",
                        "x",
                        "git@github.com:o/r.git",
                        "339fdead126101ae5d5109c35a67027895e88d85",
                        "Synced",
                        "Healthy",
                        "Succeeded",
                    ),
                    app(
                        "not-github",
                        "team-x",
                        "x",
                        "https://gitlab.example/o/r.git",
                        "339fdead126101ae5d5109c35a67027895e88d85",
                        "Synced",
                        "Healthy",
                        "Succeeded",
                    ),
                ).joinToString(",") + "]}"

        val BEFORE_FIRST_SYNC =
            "{\"items\":[" +
                listOf(
                    beforeFirstSync("team-gopher-gopher-api-alpha-kr1", "git@github.com:o/telos-gitops-team-gopher.git"),
                    beforeFirstSync("team-gopher-bad-url", "https://gitlab.example/o/r.git"),
                    APPS_FIRST,
                ).joinToString(",") + "]}"
    }
}
