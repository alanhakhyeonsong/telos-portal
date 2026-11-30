package io.telos.portal.delivery.application

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.telos.portal.delivery.application.RolloutFakes.ALPHA
import io.telos.portal.delivery.application.RolloutFakes.state
import io.telos.portal.delivery.application.RolloutFakes.target
import io.telos.portal.delivery.application.RolloutFakes.view
import io.telos.portal.delivery.application.port.outbound.rollout.ObservedRollout
import io.telos.portal.delivery.application.port.outbound.scm.StrategyFile
import io.telos.portal.delivery.application.service.GetRolloutUseCase
import io.telos.portal.delivery.domain.exception.AppNotFoundException
import io.telos.portal.delivery.domain.exception.ToolApiFailedException
import io.telos.portal.delivery.domain.model.CommitSha
import io.telos.portal.delivery.domain.model.DeliveryKey
import io.telos.portal.delivery.domain.model.DeliveryRecord
import io.telos.portal.delivery.domain.model.DeliveryStatus
import io.telos.portal.delivery.domain.model.DeliveryStrategy
import io.telos.portal.delivery.domain.model.GitOpsApplied
import io.telos.portal.delivery.domain.model.HealthStatus
import io.telos.portal.delivery.domain.model.RolloutPhase
import io.telos.portal.delivery.domain.model.RolloutView
import io.telos.portal.delivery.domain.model.StrategySwitchStage
import io.telos.portal.delivery.domain.model.SyncObserved
import io.telos.portal.delivery.domain.model.SyncStatus
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.util.UUID

/** Rollout 상태 조회: Rollout 없음 = ROLLING, 전략 전환 진행은 Git 파일, 배포 기록 상세는 진행 중 최신 기록만 */
class GetRolloutUseCaseTest :
    BehaviorSpec({
        val now = Instant.parse("2026-11-30T03:00:00Z")

        fun setup(): Triple<GetRolloutUseCase, RolloutFakes.Rollouts, Pair<RolloutFakes.Definitions, MemoryRecords>> {
            val rollouts = RolloutFakes.Rollouts()
            val definitions = RolloutFakes.Definitions()
            val records = MemoryRecords()
            val use =
                GetRolloutUseCase(
                    RolloutFakes.Sync(listOf(state(ALPHA))),
                    rollouts,
                    definitions,
                    records,
                    Clock.fixed(now, ZoneOffset.UTC),
                )
            return Triple(use, rollouts, definitions to records)
        }

        Given("카나리가 20% 에서 정지했다") {
            val (use, rollouts, _) = setup()
            rollouts.observed[ALPHA] = ObservedRollout(target(ALPHA), view(DeliveryStrategy.CANARY, RolloutPhase.PAUSED))
            When("조회하면") {
                val r = use.rollout(ALPHA)
                Then("Rollout 상태를 그대로 주고 전환 진행은 없다") {
                    r.view.strategy shouldBe DeliveryStrategy.CANARY
                    r.view.phase shouldBe RolloutPhase.PAUSED
                    r.view.canaryWeight shouldBe 20
                    r.strategySwitch.shouldBeNull()
                }
            }
        }

        Given("Application 은 있는데 Rollout 이 없다(롤링)") {
            val (use, rollouts, _) = setup()
            rollouts.observed[ALPHA] = ObservedRollout(null, RolloutView.rolling())
            When("조회하면") {
                Then("strategy ROLLING") { use.rollout(ALPHA).view.strategy shouldBe DeliveryStrategy.ROLLING }
            }
        }

        Given("점진 → 롤링 1단계 파일이 있다") {
            val (use, rollouts, deps) = setup()
            rollouts.observed[ALPHA] = ObservedRollout(target(ALPHA), view(DeliveryStrategy.CANARY, RolloutPhase.HEALTHY, detached = true))
            When("1단계를 쓴 지 5분이면") {
                deps.first.files["main"] = StrategyFile("Canary", null, null, true, now.minusSeconds(300))
                Then("SWITCHING_TO_ROLLING") {
                    use.rollout(ALPHA).strategySwitch!!.stage shouldBe StrategySwitchStage.SWITCHING_TO_ROLLING
                }
            }
            When("11분이면") {
                deps.first.files["main"] = StrategyFile("Canary", null, null, true, now.minusSeconds(660))
                Then("STRATEGY_SWITCH_STALLED") {
                    use.rollout(ALPHA).strategySwitch!!.stage shouldBe StrategySwitchStage.STRATEGY_SWITCH_STALLED
                }
            }
        }

        Given("실패하는 경우") {
            val (use, rollouts, _) = setup()
            When("범위의 Application 이 없으면") {
                Then("AppNotFoundException") {
                    shouldThrow<AppNotFoundException> { use.rollout(RolloutFakes.BETA) }
                }
            }
            When("Argo CD 조회가 실패하면") {
                rollouts.failure = 503
                Then("역할 gitops-cd 로 502") {
                    shouldThrow<ToolApiFailedException> { use.rollout(ALPHA) }.message shouldBe "gitops-cd 호출에 실패했습니다 (HTTP 503)"
                }
            }
        }

        Given("배포 기록 상세에 붙일 때") {
            val (use, rollouts, deps) = setup()
            val records = deps.second
            rollouts.observed[ALPHA] = ObservedRollout(target(ALPHA), view(DeliveryStrategy.CANARY, RolloutPhase.PAUSED))
            val t0 = Instant.parse("2026-11-30T01:00:00Z")
            val deployed =
                DeliveryRecord
                    .open(
                        UUID.randomUUID(),
                        DeliveryKey(ALPHA, CommitSha("1".repeat(40))),
                        GitOpsApplied(CommitSha("a".repeat(40)), t0),
                        t0,
                    )!!
                    .apply(SyncObserved(CommitSha("a".repeat(40)), SyncStatus.SYNCED, HealthStatus.HEALTHY, false, t0), t0)!!
            val paused =
                DeliveryRecord.open(
                    UUID.randomUUID(),
                    DeliveryKey(ALPHA, CommitSha("2".repeat(40))),
                    GitOpsApplied(CommitSha("b".repeat(40)), t0.plusSeconds(60)),
                    t0.plusSeconds(60),
                )!!
            records.insert(deployed)
            records.insert(paused)
            When("진행 중(GITOPS_APPLIED)인 최신 기록이면") {
                Then("Rollout 상태를 준다") {
                    paused.status shouldBe DeliveryStatus.GITOPS_APPLIED
                    use.forDelivery(paused).shouldNotBeNull().phase shouldBe RolloutPhase.PAUSED
                }
            }
            When("최신이 아니거나 진행 중이 아니면") {
                Then("null") { use.forDelivery(deployed).shouldBeNull() }
            }
            When("Argo CD 조회가 실패하면") {
                rollouts.failure = 502
                Then("상세를 실패시키지 않고 null") { use.forDelivery(paused).shouldBeNull() }
            }
        }
    })
