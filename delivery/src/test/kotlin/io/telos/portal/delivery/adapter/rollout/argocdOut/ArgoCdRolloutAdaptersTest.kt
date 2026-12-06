package io.telos.portal.delivery.adapter.rollout.argocdOut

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
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import io.telos.portal.common.http.ToolApiException
import io.telos.portal.delivery.adapter.support.ToolStubs
import io.telos.portal.delivery.application.port.outbound.rollout.RolloutTarget
import io.telos.portal.delivery.application.port.outbound.workload.ReplicaSetImageOutPort
import io.telos.portal.delivery.domain.model.AppName
import io.telos.portal.delivery.domain.model.CanaryWeightProgress
import io.telos.portal.delivery.domain.model.DeliveryScope
import io.telos.portal.delivery.domain.model.DeliveryStrategy
import io.telos.portal.delivery.domain.model.EnvironmentId
import io.telos.portal.delivery.domain.model.RolloutPhase
import io.telos.portal.delivery.domain.model.TenantId
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import tools.jackson.databind.json.JsonMapper
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

/**
 * Argo CD 리소스 API 로 읽는 Rollout 상태와 액션 (모양은 Argo Rollouts v1.10 Rollout·Gateway API HTTPRoute, 표준 앱 차트 0.5.0 이름 계약).
 * Rollout status 필드 모양은 Argo Rollouts 문서·CRD 기준이다(라이브 미검증, 실측은 계획 P5)
 */
class ArgoCdRolloutAdaptersTest {
    private val server = WireMockServer(options().dynamicPort())
    private val scope = DeliveryScope(TenantId("team-sample"), AppName("web"), EnvironmentId("alpha"))
    private val app = "team-sample-web-alpha"
    private val ns = "app-team-sample-web"

    @BeforeEach
    fun start() = server.start()

    @AfterEach
    fun stop() = server.stop()

    private fun application(vararg resources: String) {
        server.stubFor(
            get(urlPathEqualTo("/api/v1/applications"))
                .withQueryParam("selector", equalTo("telos.io/tenant=team-sample,telos.io/app=web,telos.io/cluster-id=alpha"))
                .willReturn(
                    aResponse().withBody(
                        """{"items":[{"metadata":{"name":"$app","labels":{}},"spec":{"source":{"repoURL":"x"}},
                           "status":{"resources":[${resources.joinToString(",")}]}}]}""",
                    ),
                ),
        )
    }

    private fun ref(
        group: String,
        version: String,
        kind: String,
        name: String,
    ) = """{"group":"$group","version":"$version","kind":"$kind","namespace":"$ns","name":"$name"}"""

    private fun live(
        kind: String,
        name: String,
        manifest: String,
    ) {
        val wrapped = JsonMapper().writeValueAsString(mapOf("manifest" to manifest))
        server.stubFor(
            get(urlPathEqualTo("/api/v1/applications/$app/resource"))
                .withQueryParam("kind", equalTo(kind))
                .withQueryParam("resourceName", equalTo(name))
                .withQueryParam("namespace", equalTo(ns))
                .willReturn(aResponse().withBody(wrapped)),
        )
    }

    /** 런타임 조회 포트 대역: 이름 → 이미지. 받은 요청은 asked 에 남긴다 */
    private class FakeReplicaSets(
        private val images: Map<String, String>,
    ) : ReplicaSetImageOutPort {
        val asked = mutableListOf<Pair<DeliveryScope, String>>()

        override fun image(
            scope: DeliveryScope,
            replicaSet: String,
        ): String? {
            asked += scope to replicaSet
            return images[replicaSet]
        }
    }

    private val rolloutRef = ref("argoproj.io", "v1alpha1", "Rollout", "web")
    private val routeRef = ref("gateway.networking.k8s.io", "v1", "HTTPRoute", "web")

    @Test
    fun `카나리 정지 - 단계·비율·이미지·정지 시각을 읽고 HTTPRoute weight 가 다르면 불일치다`() {
        application(rolloutRef, routeRef, ref("", "v1", "Service", "web"))
        live(
            "Rollout",
            "web",
            """{"spec":{"template":{"spec":{"containers":[{"image":"h/t/web@sha256:new"}]}},
                "strategy":{"canary":{"stableService":"web","canaryService":"web-canary",
                  "trafficRouting":{"plugins":{"argoproj-labs/gatewayAPI":{"httpRoute":"web","namespace":"$ns"}}},
                  "steps":[{"setWeight":20},{"pause":{}},{"setWeight":50},{"pause":{}},{"setWeight":100}]}}},
               "status":{"phase":"Paused","currentStepIndex":1,"stableRS":"6d4f8","currentPodHash":"7c9b1",
                 "canary":{"weights":{"canary":{"weight":20},"stable":{"weight":80}}},
                 "pauseConditions":[{"reason":"CanaryPauseStep","startTime":"2026-11-30T01:02:03Z"}],
                 "conditions":[{"type":"Available","lastUpdateTime":"2026-11-30T00:00:00Z"},
                   {"type":"Progressing","lastUpdateTime":"2026-11-30T01:02:04Z"}]}}""",
        )
        live(
            "HTTPRoute",
            "web",
            """{"spec":{"rules":[{"backendRefs":[{"name":"web","weight":100},{"name":"web-canary","weight":0}]}]}}""",
        )
        val replicaSets = FakeReplicaSets(mapOf("web-6d4f8" to "h/t/web@sha256:old"))
        // 정지(01:02:03) 30초 뒤에 읽었다: 비율이 다르면 경고한다 (FX-D2)
        val clock = Clock.fixed(Instant.parse("2026-11-30T01:02:33Z"), ZoneOffset.UTC)
        val observed = ArgoCdRolloutStateAdapter(ToolStubs.clients(server.baseUrl()), replicaSets, clock).rollout(scope)!!
        observed.target shouldBe RolloutTarget(app, ns, "web", "v1alpha1")
        val v = observed.view
        v.strategy shouldBe DeliveryStrategy.CANARY
        v.detached shouldBe false
        v.phase shouldBe RolloutPhase.PAUSED
        v.currentStep shouldBe 1
        v.totalSteps shouldBe 5
        // 마지막 100 을 명시한 steps: 20% 정지는 비율 단계 1/3 (FX-D3)
        v.weightProgress shouldBe CanaryWeightProgress(listOf(20, 50, 100), 1)
        v.canaryWeight shouldBe 20
        v.routeCanaryWeight shouldBe 0
        v.trafficMismatch shouldBe true
        v.routeCanaryBackend shouldBe true
        v.routeNotReady shouldBe false
        v.stableImage shouldBe "h/t/web@sha256:old"
        v.stableRevision shouldBe "6d4f8"
        v.canaryImage shouldBe "h/t/web@sha256:new"
        v.pausedSince shouldBe Instant.parse("2026-11-30T01:02:03Z")
        v.progressingSince shouldBe Instant.parse("2026-11-30T01:02:04Z")
        replicaSets.asked shouldBe listOf(scope to "web-6d4f8")
    }

    @Test
    fun `롤링 → 카나리 커밋 뒤 HTTPRoute 에 canary backendRef 가 없으면 routeNotReady 다 (2026-11-30 실측)`() {
        application(rolloutRef, routeRef)
        live(
            "Rollout",
            "web",
            """{"spec":{"template":{"spec":{"containers":[{"image":"h/t/web@sha256:new"}]}},
                "strategy":{"canary":{"stableService":"web","canaryService":"web-canary",
                  "trafficRouting":{"plugins":{"argoproj-labs/gatewayAPI":{"httpRoute":"web","namespace":"$ns"}}},
                  "steps":[{"setWeight":20},{"pause":{}},{"setWeight":100}]}}},
               "status":{"phase":"Progressing","currentStepIndex":0}}""",
        )
        // 동기화가 건너뛴 라우트: 롤링 때의 backendRef 하나뿐
        live("HTTPRoute", "web", """{"spec":{"rules":[{"backendRefs":[{"name":"web","port":80}]}]}}""")
        val v = ArgoCdRolloutStateAdapter(ToolStubs.clients(server.baseUrl()), null).rollout(scope)!!.view
        v.routeCanaryBackend shouldBe false
        v.routeCanaryWeight shouldBe null
        v.routeNotReady shouldBe true
        v.trafficMismatch shouldBe false
    }

    @Test
    fun `카나리 라우트가 Application 에 없으면 판정하지 않는다(routeCanaryBackend null)`() {
        application(rolloutRef)
        live(
            "Rollout",
            "web",
            """{"spec":{"strategy":{"canary":{"stableService":"web","canaryService":"web-canary",
                  "trafficRouting":{"plugins":{"argoproj-labs/gatewayAPI":{"httpRoute":"web"}}},"steps":[]}}},
               "status":{"phase":"Healthy"}}""",
        )
        val v = ArgoCdRolloutStateAdapter(ToolStubs.clients(server.baseUrl()), null).rollout(scope)!!.view
        v.routeCanaryBackend shouldBe null
        v.routeNotReady shouldBe false
    }

    @Test
    fun `블루그린 전환 대기 - active·preview 해시와 미리보기 주소(미리보기 HTTPRoute 첫 호스트)`() {
        application(rolloutRef, ref("gateway.networking.k8s.io", "v1", "HTTPRoute", "web-preview"))
        live(
            "Rollout",
            "web",
            """{"spec":{"template":{"spec":{"containers":[{"image":"img@sha256:new"}]}},
                "strategy":{"blueGreen":{"activeService":"web","previewService":"web-preview","autoPromotionEnabled":false}}},
               "status":{"phase":"Paused","abort":false,"stableRS":"aaa","currentPodHash":"bbb",
                 "blueGreen":{"activeSelector":"aaa","previewSelector":"bbb"}}}""",
        )
        live("HTTPRoute", "web-preview", """{"spec":{"hostnames":["web-preview.team-sample.apps.telos-srep.cloud"]}}""")
        val replicaSets = FakeReplicaSets(mapOf("web-aaa" to "img@sha256:old"))
        val v = ArgoCdRolloutStateAdapter(ToolStubs.clients(server.baseUrl()), replicaSets).rollout(scope)!!.view
        v.strategy shouldBe DeliveryStrategy.BLUE_GREEN
        v.activeRevision shouldBe "aaa"
        v.previewRevision shouldBe "bbb"
        v.previewUrl shouldBe "https://web-preview.team-sample.apps.telos-srep.cloud"
        v.currentStep.shouldBeNull()
        v.weightProgress.shouldBeNull()
        v.trafficMismatch shouldBe false
        v.stableImage shouldBe "img@sha256:old"
    }

    /** 블루그린 미리보기 중 Rollout (안정 aaa, 새 bbb) */
    private fun blueGreenInProgress() {
        application(rolloutRef)
        live(
            "Rollout",
            "web",
            """{"spec":{"template":{"spec":{"containers":[{"image":"img@sha256:new"}]}},
                "strategy":{"blueGreen":{"activeService":"web","previewService":"web-preview","autoPromotionEnabled":false}}},
               "status":{"phase":"Paused","stableRS":"aaa","currentPodHash":"bbb",
                 "blueGreen":{"activeSelector":"aaa","previewSelector":"bbb"}}}""",
        )
    }

    @Test
    fun `안정 ReplicaSet 은 Argo CD 가 아니라 런타임 조회로 읽는다 - 포트가 없거나 RS 가 없으면 안정 이미지만 비운다`() {
        blueGreenInProgress()
        // Argo CD 는 허용 목록 밖 자식 ReplicaSet 에 400 을 준다(2026-12-06 실측). 어댑터가 이 경로를 부르지 않아야 한다
        server.stubFor(
            get(urlPathEqualTo("/api/v1/applications/$app/resource"))
                .withQueryParam("kind", equalTo("ReplicaSet"))
                .willReturn(aResponse().withStatus(400)),
        )
        val off = ArgoCdRolloutStateAdapter(ToolStubs.clients(server.baseUrl()), null).rollout(scope)!!.view
        off.stableImage.shouldBeNull()
        off.canaryImage shouldBe "img@sha256:new"
        off.activeRevision shouldBe "aaa"
        val missing = ArgoCdRolloutStateAdapter(ToolStubs.clients(server.baseUrl()), FakeReplicaSets(emptyMap())).rollout(scope)!!.view
        missing.stableImage.shouldBeNull()
        server.findAll(
            getRequestedFor(urlPathEqualTo("/api/v1/applications/$app/resource"))
                .withQueryParam("kind", equalTo("ReplicaSet")),
        ) shouldBe emptyList()
    }

    @Test
    fun `런타임 조회가 403 이면 안정 이미지만 비우고 패널은 읽는다`() {
        blueGreenInProgress()
        val forbidden =
            object : ReplicaSetImageOutPort {
                override fun image(
                    scope: DeliveryScope,
                    replicaSet: String,
                ): String? = throw ToolApiException("GET", "/apis/apps/v1/namespaces/$ns/replicasets/$replicaSet", 403)
            }
        val v = ArgoCdRolloutStateAdapter(ToolStubs.clients(server.baseUrl()), forbidden).rollout(scope)!!.view
        v.stableImage.shouldBeNull()
        v.strategy shouldBe DeliveryStrategy.BLUE_GREEN
        v.previewRevision shouldBe "bbb"
    }

    @Test
    fun `해시가 허용 문자 밖이면 조회하지 않는다`() {
        application(rolloutRef)
        live(
            "Rollout",
            "web",
            """{"spec":{"template":{"spec":{"containers":[{"image":"img@sha256:new"}]}},
                "strategy":{"blueGreen":{"activeService":"web","previewService":"web-preview"}}},
               "status":{"phase":"Paused","stableRS":"../x","currentPodHash":"bbb"}}""",
        )
        val replicaSets = FakeReplicaSets(mapOf("web-../x" to "bad"))
        ArgoCdRolloutStateAdapter(ToolStubs.clients(server.baseUrl()), replicaSets)
            .rollout(scope)!!
            .view.stableImage
            .shouldBeNull()
        replicaSets.asked shouldBe emptyList()
    }

    @Test
    fun `detach Rollout(서비스 없는 canary)과 끝난 Rollout(해시 같음, 이미지 하나)`() {
        application(rolloutRef)
        live(
            "Rollout",
            "web",
            """{"spec":{"template":{"spec":{"containers":[{"image":"img@sha256:a"}]}},"strategy":{"canary":{"maxSurge":"25%"}}},
               "status":{"phase":"Healthy","stableRS":"aaa","currentPodHash":"aaa"}}""",
        )
        val v = ArgoCdRolloutStateAdapter(ToolStubs.clients(server.baseUrl()), null).rollout(scope)!!.view
        v.detached shouldBe true
        v.weightProgress.shouldBeNull()
        v.phase shouldBe RolloutPhase.HEALTHY
        v.stableImage shouldBe "img@sha256:a"
        v.canaryImage.shouldBeNull()
        v.routeCanaryWeight.shouldBeNull()
    }

    @Test
    fun `Application 이 없으면 null, Rollout 이 없으면 ROLLING`() {
        server.stubFor(get(urlPathEqualTo("/api/v1/applications")).willReturn(aResponse().withBody("""{"items":null}""")))
        val adapter = ArgoCdRolloutStateAdapter(ToolStubs.clients(server.baseUrl()), null)
        adapter.rollout(scope).shouldBeNull()
        server.resetAll()
        application(ref("apps", "v1", "Deployment", "web"))
        val observed = adapter.rollout(scope)!!
        observed.target.shouldBeNull()
        observed.view.strategy shouldBe DeliveryStrategy.ROLLING
    }

    @Test
    fun `Service selector 의 Rollouts 해시 라벨 유무, Service 가 없으면 null`() {
        application(ref("", "v1", "Service", "web"))
        live("Service", "web", """{"spec":{"selector":{"app.kubernetes.io/name":"web","rollouts-pod-template-hash":"aaa"}}}""")
        val adapter = ArgoCdRolloutStateAdapter(ToolStubs.clients(server.baseUrl()), null)
        adapter.serviceSelectorHashed(scope) shouldBe true
        live("Service", "web", """{"spec":{"selector":{"app.kubernetes.io/name":"web"}}}""")
        adapter.serviceSelectorHashed(scope) shouldBe false
        server.resetAll()
        application()
        adapter.serviceSelectorHashed(scope).shouldBeNull()
    }

    @Test
    fun `액션은 액션 계정 토큰으로 조회에서 얻은 위치에 보내고, 계정이 없으면 쓸 수 없다`() {
        server.stubFor(post(urlPathEqualTo("/api/v1/applications/$app/resource/actions")).willReturn(aResponse().withBody("{}")))
        val adapter = ArgoCdRolloutActionAdapter(ToolStubs.clients(server.baseUrl()))
        adapter.available() shouldBe true
        adapter.run(RolloutTarget(app, ns, "web", "v1alpha1"), "abort") shouldBe true
        server.verify(
            postRequestedFor(urlPathEqualTo("/api/v1/applications/$app/resource/actions"))
                .withHeader("Authorization", equalTo("Bearer cd-action-token"))
                .withQueryParam("group", equalTo("argoproj.io"))
                .withQueryParam("version", equalTo("v1alpha1"))
                .withRequestBody(equalTo("\"abort\"")),
        )
        val disabled = ArgoCdRolloutActionAdapter(ToolStubs.clients(server.baseUrl(), withAction = false))
        disabled.available() shouldBe false
        shouldThrow<IllegalStateException> { disabled.run(RolloutTarget(app, ns, "web", "v1alpha1"), "abort") }
    }
}
