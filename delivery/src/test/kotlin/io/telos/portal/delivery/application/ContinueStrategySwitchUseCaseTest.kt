package io.telos.portal.delivery.application

import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.telos.portal.delivery.application.RolloutFakes.ALPHA
import io.telos.portal.delivery.application.RolloutFakes.BETA
import io.telos.portal.delivery.application.RolloutFakes.REV
import io.telos.portal.delivery.application.RolloutFakes.state
import io.telos.portal.delivery.application.port.outbound.cd.AppSyncState
import io.telos.portal.delivery.application.port.outbound.scm.StrategyFile
import io.telos.portal.delivery.application.service.ContinueStrategySwitchUseCase
import io.telos.portal.delivery.application.service.support.DeployEnvPolicy
import io.telos.portal.delivery.application.service.support.PollSettings
import io.telos.portal.delivery.domain.model.EnvironmentId
import io.telos.portal.delivery.domain.model.HealthStatus
import io.telos.portal.delivery.domain.model.SyncStatus
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

/** 점진 → 롤링 2단계: 1단계 리비전으로 Synced·Healthy 이고 Service 해시가 없을 때만 RollingUpdate 를 쓴다. 10분 넘으면 멈춤 */
class ContinueStrategySwitchUseCaseTest :
    BehaviorSpec({
        val now = Instant.parse("2026-11-30T03:00:00Z")
        val detach = StrategyFile("Canary", null, null, true, now.minusSeconds(120))

        class Fixture(
            states: List<AppSyncState>,
        ) {
            val rollouts = RolloutFakes.Rollouts()
            val definitions = RolloutFakes.Definitions()
            val refresher = RolloutFakes.Refresher()
            val use =
                ContinueStrategySwitchUseCase(
                    RolloutFakes.Sync(states),
                    rollouts,
                    definitions,
                    refresher,
                    DeployEnvPolicy(PollSettings(EnvironmentId("alpha"))),
                    Clock.fixed(now, ZoneOffset.UTC),
                )

            init {
                states.forEach { rollouts.hashed[it.scope] = false }
            }
        }

        Given("Alpha 앱이 1단계(detach)를 썼다") {
            When("1단계 리비전으로 Synced·Healthy 이고 Service 해시가 없으면") {
                val f = Fixture(listOf(state(ALPHA)))
                f.definitions.files["main"] = detach
                f.definitions.files[REV.value] = detach
                val report = f.use.continueSwitches()
                Then("RollingUpdate 를 기본 브랜치에 커밋한다(파일을 지우지 않는다)") {
                    report.advanced shouldBe 1
                    val (content, message) = f.definitions.commits.single()
                    content shouldContain "strategy: RollingUpdate"
                    message shouldContain "(2/2)"
                }
                Then("커밋 뒤 Application 을 hard refresh 한다") {
                    f.refresher.refreshed shouldBe listOf(ALPHA)
                }
            }
            When("2단계 커밋 뒤 hard refresh 가 실패하면") {
                val f = Fixture(listOf(state(ALPHA)))
                f.definitions.files["main"] = detach
                f.definitions.files[REV.value] = detach
                f.refresher.failure = 502
                val report = f.use.continueSwitches()
                Then("전환은 진행한 것으로 센다(최선 노력)") {
                    report.advanced shouldBe 1
                    f.definitions.commits.size shouldBe 1
                }
            }
            When("Service selector 에 아직 Rollouts 해시가 있으면") {
                val f = Fixture(listOf(state(ALPHA)))
                f.definitions.files["main"] = detach
                f.definitions.files[REV.value] = detach
                f.rollouts.hashed[ALPHA] = true
                Then("기다린다") {
                    f.use.continueSwitches().advanced shouldBe 0
                    f.definitions.commits.shouldBeEmpty()
                }
            }
            When("동기화 리비전이 아직 1단계 전 파일이면") {
                val f = Fixture(listOf(state(ALPHA)))
                f.definitions.files["main"] = detach
                f.definitions.files[REV.value] = StrategyFile("Canary", "standard", true, false, null)
                Then("기다린다") { f.use.continueSwitches().advanced shouldBe 0 }
            }
            When("Progressing 이면") {
                val f = Fixture(listOf(state(ALPHA, health = HealthStatus.PROGRESSING)))
                f.definitions.files["main"] = detach
                f.definitions.files[REV.value] = detach
                Then("기다린다") { f.use.continueSwitches().advanced shouldBe 0 }
            }
            When("OutOfSync 로 10분 넘게 머물면") {
                val f = Fixture(listOf(state(ALPHA, sync = SyncStatus.OUT_OF_SYNC)))
                f.definitions.files["main"] = StrategyFile("Canary", null, null, true, now.minusSeconds(601))
                val report = f.use.continueSwitches()
                Then("STRATEGY_SWITCH_STALLED 로 센다(쓰지 않는다)") {
                    report.stalled shouldBe 1
                    report.advanced shouldBe 0
                    f.definitions.commits.shouldBeEmpty()
                }
            }
        }

        Given("Alpha·Beta 앱이 1단계를 병합했다") {
            When("두 환경 모두 준비됐으면") {
                val f = Fixture(listOf(state(ALPHA), state(BETA)))
                f.definitions.files["main"] = detach
                f.definitions.files[REV.value] = detach
                val report = f.use.continueSwitches()
                Then("2단계 PR 을 연다(앞서 남은 같은 브랜치는 지운다)") {
                    report.advanced shouldBe 1
                    f.definitions.proposed
                        .single()
                        .first shouldBe "telos/strategy/web-rolling"
                    f.definitions.deleted shouldBe listOf("telos/strategy/web-rolling")
                }
                Then("PR 은 병합 전이라 refresh 하지 않는다") {
                    f.refresher.refreshed.shouldBeEmpty()
                }
            }
            When("2단계 PR 이 이미 열려 있으면") {
                val f = Fixture(listOf(state(ALPHA), state(BETA)))
                f.definitions.files["main"] = detach
                f.definitions.files[REV.value] = detach
                f.definitions.open += "telos/strategy/web-rolling"
                Then("다시 열지 않는다") {
                    f.use.continueSwitches().advanced shouldBe 0
                    f.definitions.proposed.shouldBeEmpty()
                }
            }
            When("한 환경만 준비됐으면") {
                val f = Fixture(listOf(state(ALPHA), state(BETA, revision = null)))
                f.definitions.files["main"] = detach
                f.definitions.files[REV.value] = detach
                Then("기다린다") { f.use.continueSwitches().advanced shouldBe 0 }
            }
        }

        Given("전환 중이 아닌 앱") {
            When("전략 파일이 없거나 detach 가 아니면") {
                val f = Fixture(listOf(state(ALPHA)))
                f.definitions.files["main"] = StrategyFile("Canary", "standard", true, false, null)
                Then("아무것도 하지 않는다") {
                    f.use.continueSwitches() shouldBe
                        io.telos.portal.delivery.application.port.inbound.strategy
                            .StrategySwitchReport(0, 0)
                }
            }
            When("한 앱의 저장소 쓰기가 실패하면") {
                val f = Fixture(listOf(state(ALPHA)))
                f.definitions.files["main"] = detach
                f.definitions.files[REV.value] = detach
                f.definitions.writeFailure = 409
                Then("예외를 밖으로 내지 않고 다음 주기를 기다린다") { f.use.continueSwitches().advanced shouldBe 0 }
            }
        }
    })
