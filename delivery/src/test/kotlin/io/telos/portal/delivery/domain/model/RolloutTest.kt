package io.telos.portal.delivery.domain.model

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.telos.portal.delivery.domain.exception.RolloutStateConflictException
import io.telos.portal.delivery.domain.model.DeliveryFixtures.applied
import io.telos.portal.delivery.domain.model.DeliveryFixtures.finished
import io.telos.portal.delivery.domain.model.DeliveryFixtures.open
import io.telos.portal.delivery.domain.model.DeliveryFixtures.sync
import io.telos.portal.delivery.domain.model.DeliveryFixtures.then
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant

/** 점진 배포 상태 판정 (계획서 핵심 로직 2·3, ADR 0035) */
class RolloutTest {
    private fun view(
        strategy: DeliveryStrategy,
        phase: RolloutPhase?,
        detached: Boolean = false,
        canary: Int? = null,
        route: Int? = null,
    ) = RolloutView(strategy, detached, phase, false, null, null, canary, route, null, null, null, null, null, null)

    @Test
    fun `동작마다 허용 상태 표 (카나리 다음 단계는 Paused 만, 끝까지는 카나리 진행 중·블루그린 Paused, 중단은 진행 중)`() {
        val canary = DeliveryStrategy.CANARY
        val bg = DeliveryStrategy.BLUE_GREEN
        val allowed =
            listOf(
                Triple(canary, RolloutPhase.PAUSED, RolloutAction.ADVANCE) to "resume",
                Triple(canary, RolloutPhase.PAUSED, RolloutAction.PROMOTE_FULL) to "promote-full",
                Triple(canary, RolloutPhase.PROGRESSING, RolloutAction.PROMOTE_FULL) to "promote-full",
                Triple(bg, RolloutPhase.PAUSED, RolloutAction.PROMOTE_FULL) to "promote-full",
                Triple(canary, RolloutPhase.PAUSED, RolloutAction.ABORT) to "abort",
                Triple(canary, RolloutPhase.PROGRESSING, RolloutAction.ABORT) to "abort",
                Triple(bg, RolloutPhase.PAUSED, RolloutAction.ABORT) to "abort",
                Triple(bg, RolloutPhase.PROGRESSING, RolloutAction.ABORT) to "abort",
            )
        allowed.forEach { (c, tool) -> view(c.first, c.second).toolActionFor(c.third) shouldBe tool }
        val denied =
            listOf(
                Triple(canary, RolloutPhase.PROGRESSING, RolloutAction.ADVANCE),
                Triple(bg, RolloutPhase.PAUSED, RolloutAction.ADVANCE),
                Triple(bg, RolloutPhase.PROGRESSING, RolloutAction.PROMOTE_FULL),
                Triple(canary, RolloutPhase.HEALTHY, RolloutAction.ABORT),
                Triple(canary, RolloutPhase.DEGRADED, RolloutAction.PROMOTE_FULL),
                Triple(canary, RolloutPhase.UNKNOWN, RolloutAction.ADVANCE),
            )
        denied.forEach { (s, p, a) -> shouldThrow<RolloutStateConflictException> { view(s, p).toolActionFor(a) } }
    }

    @Test
    fun `Rollout 이 없거나(롤링) detach 상태면 어떤 동작도 409 이고 메시지에 지금 상태가 있다`() {
        RolloutAction.entries.forEach { a ->
            shouldThrow<RolloutStateConflictException> { RolloutView.rolling().toolActionFor(a) }.message!! shouldContain "Rollout 없음"
            shouldThrow<RolloutStateConflictException> {
                view(DeliveryStrategy.CANARY, RolloutPhase.PAUSED, detached = true).toolActionFor(a)
            }.message!! shouldContain "PAUSED"
        }
    }

    @Test
    fun `카나리 비율이 Rollout 과 HTTPRoute 에서 다르면 trafficMismatch, 값이 없거나 블루그린이면 아니다`() {
        view(DeliveryStrategy.CANARY, RolloutPhase.PAUSED, canary = 20, route = 0).trafficMismatch shouldBe true
        view(DeliveryStrategy.CANARY, RolloutPhase.PAUSED, canary = 20, route = 20).trafficMismatch shouldBe false
        view(DeliveryStrategy.CANARY, RolloutPhase.PAUSED, canary = 20, route = null).trafficMismatch shouldBe false
        view(DeliveryStrategy.BLUE_GREEN, RolloutPhase.PAUSED, canary = 20, route = 0).trafficMismatch shouldBe false
    }

    @Test
    fun `카나리 라우트에 canary backendRef 가 없으면 routeNotReady, 있거나 모르거나 detach·블루그린이면 아니다`() {
        fun routed(
            strategy: DeliveryStrategy,
            backend: Boolean?,
            detached: Boolean = false,
        ) = view(strategy, RolloutPhase.PROGRESSING, detached).copy(routeCanaryBackend = backend)
        routed(DeliveryStrategy.CANARY, backend = false).routeNotReady shouldBe true
        routed(DeliveryStrategy.CANARY, backend = true).routeNotReady shouldBe false
        routed(DeliveryStrategy.CANARY, backend = null).routeNotReady shouldBe false
        routed(DeliveryStrategy.CANARY, backend = false, detached = true).routeNotReady shouldBe false
        routed(DeliveryStrategy.BLUE_GREEN, backend = false).routeNotReady shouldBe false
        RolloutView.rolling().routeNotReady shouldBe false
    }

    @Test
    fun `진행 중은 Paused·Progressing 이고 phase 는 대소문자 무관, 모르는 값은 UNKNOWN`() {
        view(DeliveryStrategy.CANARY, RolloutPhase.PAUSED).inProgress shouldBe true
        view(DeliveryStrategy.CANARY, RolloutPhase.PROGRESSING).inProgress shouldBe true
        view(DeliveryStrategy.CANARY, RolloutPhase.HEALTHY).inProgress shouldBe false
        RolloutView.rolling().inProgress shouldBe false
        RolloutPhase.of("Paused") shouldBe RolloutPhase.PAUSED
        RolloutPhase.of("Weird") shouldBe RolloutPhase.UNKNOWN
        RolloutPhase.of(null) shouldBe RolloutPhase.UNKNOWN
    }

    @Test
    fun `전략 차트 값 대응 (Recreate 는 포털 전략이 아니다)`() {
        DeliveryStrategy.ofChartValue("Canary") shouldBe DeliveryStrategy.CANARY
        DeliveryStrategy.ofChartValue("RollingUpdate") shouldBe DeliveryStrategy.ROLLING
        DeliveryStrategy.ofChartValue("Recreate") shouldBe null
    }

    @Test
    fun `전환 1단계는 10분까지 대기, 넘으면 멈춤, 시각을 모르면 멈춤으로 보지 않는다 (경계 10분)`() {
        val t = Instant.parse("2026-11-30T00:00:00Z")
        StrategySwitch.of(t, t.plus(Duration.ofMinutes(10))).stage shouldBe StrategySwitchStage.SWITCHING_TO_ROLLING
        StrategySwitch.of(t, t.plus(Duration.ofMinutes(10)).plusSeconds(1)).stage shouldBe StrategySwitchStage.STRATEGY_SWITCH_STALLED
        StrategySwitch.of(null, t.plus(Duration.ofDays(1))).stage shouldBe StrategySwitchStage.SWITCHING_TO_ROLLING
    }

    @Test
    fun `배포 기록 상태 기계는 그대로다 - 카나리 정지(Suspended)·진행(Progressing)은 진행 중, 중단(Degraded)은 DEGRADED (PD-D6)`() {
        val applied = open().then(finished(), applied())
        applied.status shouldBe DeliveryStatus.GITOPS_APPLIED
        applied.then(sync(health = HealthStatus.SUSPENDED)).status shouldBe DeliveryStatus.GITOPS_APPLIED
        applied.then(sync(health = HealthStatus.PROGRESSING)).status shouldBe DeliveryStatus.GITOPS_APPLIED
        applied.then(sync(health = HealthStatus.SUSPENDED), sync(health = HealthStatus.DEGRADED)).status shouldBe DeliveryStatus.DEGRADED
        applied.then(sync(health = HealthStatus.SUSPENDED), sync()).status shouldBe DeliveryStatus.DEPLOYED
    }
}
