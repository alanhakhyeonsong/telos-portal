package io.telos.portal.delivery.application

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import io.kotest.matchers.string.shouldStartWith
import io.telos.portal.common.http.ToolApiException
import io.telos.portal.delivery.application.RolloutFakes.ALPHA
import io.telos.portal.delivery.application.RolloutFakes.BETA
import io.telos.portal.delivery.application.RolloutFakes.TEAM
import io.telos.portal.delivery.application.RolloutFakes.WEB
import io.telos.portal.delivery.application.RolloutFakes.state
import io.telos.portal.delivery.application.RolloutFakes.target
import io.telos.portal.delivery.application.RolloutFakes.view
import io.telos.portal.delivery.application.port.inbound.strategy.ChangeStrategyCommand
import io.telos.portal.delivery.application.port.inbound.strategy.StrategyChangeMode
import io.telos.portal.delivery.application.port.outbound.cd.AppSyncState
import io.telos.portal.delivery.application.port.outbound.quota.NamespaceCapacity
import io.telos.portal.delivery.application.port.outbound.quota.QuotaOutPort
import io.telos.portal.delivery.application.port.outbound.rollout.ObservedRollout
import io.telos.portal.delivery.application.port.outbound.scm.StrategyFile
import io.telos.portal.delivery.application.service.ChangeDeliveryStrategyUseCase
import io.telos.portal.delivery.application.service.support.DeployEnvPolicy
import io.telos.portal.delivery.application.service.support.PollSettings
import io.telos.portal.delivery.domain.exception.AppNotFoundException
import io.telos.portal.delivery.domain.exception.ChartVersionUnsupportedException
import io.telos.portal.delivery.domain.exception.RolloutInProgressException
import io.telos.portal.delivery.domain.exception.RolloutScaleDownPendingException
import io.telos.portal.delivery.domain.exception.StrategyNotSupportedException
import io.telos.portal.delivery.domain.exception.ToolApiFailedException
import io.telos.portal.delivery.domain.model.AppName
import io.telos.portal.delivery.domain.model.CanaryPreset
import io.telos.portal.delivery.domain.model.DeliveryScope
import io.telos.portal.delivery.domain.model.DeliveryStrategy
import io.telos.portal.delivery.domain.model.EnvironmentId
import io.telos.portal.delivery.domain.model.QuotaUsage
import io.telos.portal.delivery.domain.model.QuotaWarning
import io.telos.portal.delivery.domain.model.QuotaWarningKind
import io.telos.portal.delivery.domain.model.RolloutPhase
import io.telos.portal.delivery.domain.model.RolloutView
import io.telos.portal.delivery.domain.model.WorkloadFootprint
import java.math.BigDecimal
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

/** 배포 전략 변경: values-strategy.yaml 을 통째로 쓴다. 자동 배포 환경만이면 커밋, 아니면 PR. 점진 → 롤링은 1단계(detach)만 */
class ChangeDeliveryStrategyUseCaseTest :
    BehaviorSpec({
        val now = Instant.parse("2026-11-30T03:00:00Z")

        class Fixture(
            states: List<AppSyncState>,
            quotas: QuotaOutPort? = null,
            val replicaSets: RolloutFakes.ReplicaSets? = null,
        ) {
            val sync = RolloutFakes.Sync(states)
            val rollouts = RolloutFakes.Rollouts()
            val definitions = RolloutFakes.Definitions()
            val refresher = RolloutFakes.Refresher()
            val use =
                ChangeDeliveryStrategyUseCase(
                    sync,
                    rollouts,
                    definitions,
                    refresher,
                    DeployEnvPolicy(PollSettings(EnvironmentId("alpha"))),
                    PollSettings(EnvironmentId("alpha")),
                    quotas,
                    replicaSets,
                    Clock.fixed(now, ZoneOffset.UTC),
                )

            init {
                states.forEach { rollouts.observed[it.scope] = ObservedRollout(null, RolloutView.rolling()) }
            }
        }

        fun command(
            strategy: DeliveryStrategy,
            preset: CanaryPreset = CanaryPreset.STANDARD,
        ) = ChangeStrategyCommand(TEAM, WEB, strategy, preset, true, "dev\nx", "trace-abcdef123")

        Given("Alpha 만 있는 롤링 앱") {
            When("카나리로 바꾸면") {
                val f = Fixture(listOf(state(ALPHA)))
                val r = f.use.change(command(DeliveryStrategy.CANARY))
                Then("기본 브랜치에 values-strategy.yaml 을 통째로 커밋한다(프리셋·수동 정지, detach 없음)") {
                    r.mode shouldBe StrategyChangeMode.COMMIT
                    r.twoStep shouldBe false
                    r.gitopsCommit!!.value shouldBe "c".repeat(40)
                    val (content, message) = f.definitions.commits.single()
                    content shouldContain "  strategy: Canary\n  progressive:\n    preset: standard\n    manualGate: true\n"
                    content shouldNotContain "detach"
                    message shouldStartWith "strategy(web): Canary"
                    message shouldContain "trace-abcdef123"
                    // 사용자 이름의 줄바꿈은 지운다
                    message shouldContain "dev_x"
                }
                Then("커밋 뒤 그 환경 Application 을 hard refresh 한다(오래된 매니페스트 캐시로 HTTPRoute 를 건너뛰지 않게)") {
                    f.refresher.refreshed shouldBe listOf(ALPHA)
                }
            }
            When("커밋 뒤 hard refresh 가 실패하면") {
                val f = Fixture(listOf(state(ALPHA)))
                f.refresher.failure = 502
                val r = f.use.change(command(DeliveryStrategy.CANARY))
                Then("요청은 실패하지 않고 커밋 결과를 준다(최선 노력)") {
                    r.mode shouldBe StrategyChangeMode.COMMIT
                    f.definitions.commits.size shouldBe 1
                }
            }
            When("블루그린으로 바꾸면") {
                val f = Fixture(listOf(state(ALPHA)))
                f.use.change(command(DeliveryStrategy.BLUE_GREEN))
                Then("프리셋 없이 manualGate 만") {
                    val content =
                        f.definitions.commits
                            .single()
                            .first
                    content shouldContain "strategy: BlueGreen"
                    content shouldNotContain "preset"
                }
            }
            When("이미 같은 값이면") {
                val f = Fixture(listOf(state(ALPHA)))
                f.definitions.files["main"] = StrategyFile("Canary", "fast", true, false, null)
                val r = f.use.change(command(DeliveryStrategy.CANARY, CanaryPreset.FAST))
                Then("쓰지 않고 UNCHANGED") {
                    r.mode shouldBe StrategyChangeMode.UNCHANGED
                    f.definitions.commits.shouldBeEmpty()
                }
            }
        }

        Given("블루그린 쿼터 경고 (PD-D7, 차단하지 않는다)") {
            val mi = BigDecimal(1024L * 1024L)
            val workload = WorkloadFootprint(2, BigDecimal("0.5"), BigDecimal(256) * mi)

            fun quota(cpuUsed: String) =
                QuotaUsage(
                    "q",
                    mapOf("requests.cpu" to BigDecimal(2), "pods" to BigDecimal(4)),
                    mapOf("requests.cpu" to BigDecimal(cpuUsed)),
                )

            fun port(answer: (DeliveryScope) -> NamespaceCapacity?) =
                object : QuotaOutPort {
                    override fun capacity(scope: DeliveryScope) = answer(scope)
                }
            When("여유가 충분하면") {
                val f = Fixture(listOf(state(ALPHA)), port { NamespaceCapacity(workload, listOf(quota("0.5"))) })
                val r = f.use.change(command(DeliveryStrategy.BLUE_GREEN))
                Then("경고 없이 커밋한다") {
                    r.warnings.shouldBeEmpty()
                    r.mode shouldBe StrategyChangeMode.COMMIT
                }
            }
            When("cpu 여유가 부족하면") {
                val f = Fixture(listOf(state(ALPHA)), port { NamespaceCapacity(workload, listOf(quota("1.5"))) })
                val r = f.use.change(command(DeliveryStrategy.BLUE_GREEN))
                Then("경고를 주고 그래도 커밋한다") {
                    r.warnings shouldBe
                        listOf(QuotaWarning(EnvironmentId("alpha"), QuotaWarningKind.INSUFFICIENT, "requests.cpu", "1000m", "500m", null))
                    f.definitions.commits.size shouldBe 1
                }
            }
            When("쿼터가 없으면") {
                val f = Fixture(listOf(state(ALPHA)), port { NamespaceCapacity(workload, emptyList()) })
                Then("확인 못함") {
                    f.use
                        .change(command(DeliveryStrategy.BLUE_GREEN))
                        .warnings
                        .single()
                        .kind shouldBe QuotaWarningKind.UNVERIFIED
                }
            }
            When("조회 권한이 없으면(403)") {
                val f = Fixture(listOf(state(ALPHA)), port { throw ToolApiException("GET", "/api/v1/namespaces/x/resourcequotas", 403) })
                val r = f.use.change(command(DeliveryStrategy.BLUE_GREEN))
                Then("확인 못함(권한) 경고로 진행한다") {
                    r.warnings.single().reason shouldBe "조회 권한이 없습니다 (HTTP 403)"
                    r.mode shouldBe StrategyChangeMode.COMMIT
                }
            }
            When("런타임 조회가 꺼졌거나 그 환경 클러스터가 없으면") {
                val off = Fixture(listOf(state(ALPHA)))
                val missing = Fixture(listOf(state(ALPHA)), port { null })
                Then("확인 못함") {
                    off.use
                        .change(command(DeliveryStrategy.BLUE_GREEN))
                        .warnings
                        .single()
                        .reason!! shouldContain "런타임 조회가 꺼져"
                    missing.use
                        .change(command(DeliveryStrategy.BLUE_GREEN))
                        .warnings
                        .single()
                        .reason!! shouldContain "클러스터가 없습니다"
                }
            }
            When("카나리로 바꾸면") {
                val f = Fixture(listOf(state(ALPHA)), port { error("부르면 안 된다") })
                Then("쿼터를 보지 않는다") {
                    f.use
                        .change(command(DeliveryStrategy.CANARY))
                        .warnings
                        .shouldBeEmpty()
                }
            }
        }

        Given("Alpha 와 Beta 가 있는 앱") {
            When("카나리로 바꾸면") {
                val f = Fixture(listOf(state(ALPHA), state(BETA)))
                val r = f.use.change(command(DeliveryStrategy.CANARY))
                Then("파일이 앱 공통이라 Beta 에도 걸리므로 PR 을 연다") {
                    r.mode shouldBe StrategyChangeMode.PULL_REQUEST
                    r.pullRequestUrl shouldBe "https://github.com/o/r/pull/1"
                    val (branch, files, _) = f.definitions.proposed.single()
                    branch shouldBe "telos/strategy/web-canary-trace-a"
                    files.keys shouldBe setOf("apps/web/values-strategy.yaml")
                }
                Then("PR 은 병합 전이라 refresh 하지 않는다") {
                    f.refresher.refreshed.shouldBeEmpty()
                }
            }
        }

        Given("카나리로 배포된 Alpha 앱") {
            When("롤링으로 바꾸면") {
                val f = Fixture(listOf(state(ALPHA)))
                f.rollouts.observed[ALPHA] = ObservedRollout(target(ALPHA), view(DeliveryStrategy.CANARY, RolloutPhase.HEALTHY))
                val r = f.use.change(command(DeliveryStrategy.ROLLING))
                Then("1단계만 쓴다: 지금 점진 전략 + detach: true, 시각 주석") {
                    r.twoStep shouldBe true
                    val content =
                        f.definitions.commits
                            .single()
                            .first
                    content shouldContain "# telos-portal detach-requested-at: 2026-11-30T03:00:00Z\n"
                    content shouldContain "  strategy: Canary\n  progressive:\n    detach: true\n"
                    content shouldNotContain "RollingUpdate"
                }
            }
            When("1단계가 이미 쓰여 있는데 다시 롤링을 요청하면") {
                val f = Fixture(listOf(state(ALPHA)))
                f.rollouts.observed[ALPHA] = ObservedRollout(target(ALPHA), view(DeliveryStrategy.CANARY, RolloutPhase.HEALTHY))
                f.definitions.files["main"] = StrategyFile("Canary", null, null, true, now.minusSeconds(60))
                Then("처음 시각을 두고 쓰지 않는다") {
                    f.use.change(command(DeliveryStrategy.ROLLING)).mode shouldBe StrategyChangeMode.UNCHANGED
                }
            }
            When("detach 된 Rollout 이 남은 상태에서 롤링을 요청하면") {
                val f = Fixture(listOf(state(ALPHA)))
                f.rollouts.observed[ALPHA] =
                    ObservedRollout(target(ALPHA), view(DeliveryStrategy.CANARY, RolloutPhase.HEALTHY, detached = true))
                val r = f.use.change(command(DeliveryStrategy.ROLLING))
                Then("바로 RollingUpdate 를 쓴다(1단계가 이미 반영됐다)") {
                    r.twoStep shouldBe false
                    f.definitions.commits
                        .single()
                        .first shouldContain "strategy: RollingUpdate"
                }
            }
        }

        Given("롤링 전환(detach) 전 정리 확인") {
            fun canary(f: Fixture) {
                f.rollouts.observed[ALPHA] = ObservedRollout(target(ALPHA), view(DeliveryStrategy.CANARY, RolloutPhase.HEALTHY))
            }
            When("안정 ReplicaSet 만 남아 있으면") {
                val rs = RolloutFakes.ReplicaSets(mutableMapOf(ALPHA to emptyList()))
                val f = Fixture(listOf(state(ALPHA)), replicaSets = rs)
                canary(f)
                val r = f.use.change(command(DeliveryStrategy.ROLLING))
                Then("통과해 1단계를 쓰고 경고가 없다") {
                    r.twoStep shouldBe true
                    r.warnings.shouldBeEmpty()
                    f.definitions.commits.size shouldBe 1
                }
            }
            When("런타임 조회 포트가 없으면") {
                val f = Fixture(listOf(state(ALPHA)))
                canary(f)
                val r = f.use.change(command(DeliveryStrategy.ROLLING))
                Then("거부하지 않고 확인 못함 경고를 달아 통과한다") {
                    r.twoStep shouldBe true
                    r.warnings.single().kind shouldBe QuotaWarningKind.SCALE_DOWN_UNVERIFIED
                    r.warnings.single().environment shouldBe ALPHA.environment
                }
            }
            When("그 환경의 런타임 조회 클러스터가 없으면") {
                val f = Fixture(listOf(state(ALPHA)), replicaSets = RolloutFakes.ReplicaSets())
                canary(f)
                Then("경고만 달고 통과한다") {
                    f.use
                        .change(command(DeliveryStrategy.ROLLING))
                        .warnings
                        .single()
                        .kind shouldBe QuotaWarningKind.SCALE_DOWN_UNVERIFIED
                }
            }
            When("안정 해시를 모르면") {
                val rs = RolloutFakes.ReplicaSets(mutableMapOf(ALPHA to listOf("web-aaaa")))
                val f = Fixture(listOf(state(ALPHA)), replicaSets = rs)
                f.rollouts.observed[ALPHA] =
                    ObservedRollout(target(ALPHA), view(DeliveryStrategy.CANARY, RolloutPhase.HEALTHY, stableRevision = null))
                Then("조회하지 않고 경고만 달아 통과한다") {
                    f.use
                        .change(command(DeliveryStrategy.ROLLING))
                        .warnings
                        .single()
                        .kind shouldBe QuotaWarningKind.SCALE_DOWN_UNVERIFIED
                    rs.calls.shouldBeEmpty()
                }
            }
            When("detach 가 아닌 롤링 → 카나리, 이미 detach 된 Rollout, 이미 쓰인 1단계면") {
                val rs = RolloutFakes.ReplicaSets(mutableMapOf(ALPHA to listOf("web-aaaa")))
                Then("ReplicaSet 을 보지 않는다") {
                    val rolling = Fixture(listOf(state(ALPHA)), replicaSets = rs)
                    rolling.use
                        .change(command(DeliveryStrategy.CANARY))
                        .warnings
                        .shouldBeEmpty()
                    val detached = Fixture(listOf(state(ALPHA)), replicaSets = rs)
                    detached.rollouts.observed[ALPHA] =
                        ObservedRollout(target(ALPHA), view(DeliveryStrategy.CANARY, RolloutPhase.HEALTHY, detached = true))
                    detached.use.change(command(DeliveryStrategy.ROLLING)).twoStep shouldBe false
                    val written = Fixture(listOf(state(ALPHA)), replicaSets = rs)
                    canary(written)
                    written.definitions.files["main"] = StrategyFile("Canary", null, null, true, now.minusSeconds(60))
                    written.use.change(command(DeliveryStrategy.ROLLING)).mode shouldBe StrategyChangeMode.UNCHANGED
                    rs.calls.shouldBeEmpty()
                }
            }
        }

        Given("거부하는 경우") {
            When("worker 앱을 카나리로 바꾸면") {
                val f = Fixture(listOf(state(ALPHA)))
                f.definitions.workload = "worker"
                Then("422 STRATEGY_NOT_SUPPORTED, 롤링은 된다") {
                    shouldThrow<StrategyNotSupportedException> { f.use.change(command(DeliveryStrategy.CANARY)) }
                    f.use.change(command(DeliveryStrategy.ROLLING)).mode shouldBe StrategyChangeMode.COMMIT
                }
            }
            When("어느 환경이든 Rollout 이 정지·진행 중이면") {
                val f = Fixture(listOf(state(ALPHA), state(BETA)))
                f.rollouts.observed[BETA] = ObservedRollout(target(BETA), view(DeliveryStrategy.CANARY, RolloutPhase.PAUSED))
                Then("409 ROLLOUT_IN_PROGRESS") {
                    shouldThrow<RolloutInProgressException> { f.use.change(command(DeliveryStrategy.BLUE_GREEN)) }
                    f.definitions.proposed.shouldBeEmpty()
                }
            }
            When("롤링 전환(detach)인데 이전 버전 ReplicaSet 이 남아 있으면") {
                val rs = RolloutFakes.ReplicaSets(mutableMapOf(ALPHA to listOf("web-aaaa", "web-bbbb")))
                val f = Fixture(listOf(state(ALPHA)), replicaSets = rs)
                f.rollouts.observed[ALPHA] = ObservedRollout(target(ALPHA), view(DeliveryStrategy.CANARY, RolloutPhase.HEALTHY))
                Then("409 ROLLOUT_SCALE_DOWN_PENDING, 이름을 알리고 쓰지 않는다. 안정 RS 는 <rollout>-<stableRS> 로 넘긴다") {
                    val e = shouldThrow<RolloutScaleDownPendingException> { f.use.change(command(DeliveryStrategy.ROLLING)) }
                    e.message!! shouldContain "alpha: ReplicaSet web-aaaa, web-bbbb)"
                    rs.calls.single() shouldBe Triple(ALPHA, "web", "web-6d4f8")
                    f.definitions.commits.shouldBeEmpty()
                    f.definitions.proposed.shouldBeEmpty()
                }
            }
            When("남은 ReplicaSet 이 6개 이상이면") {
                val names = (1..8).map { "web-rs$it" }
                val rs = RolloutFakes.ReplicaSets(mutableMapOf(ALPHA to names))
                val f = Fixture(listOf(state(ALPHA)), replicaSets = rs)
                f.rollouts.observed[ALPHA] = ObservedRollout(target(ALPHA), view(DeliveryStrategy.CANARY, RolloutPhase.HEALTHY))
                Then("5개만 적고 나머지는 외 N개로 줄인다") {
                    val e = shouldThrow<RolloutScaleDownPendingException> { f.use.change(command(DeliveryStrategy.ROLLING)) }
                    e.message!! shouldContain "alpha: ReplicaSet web-rs1, web-rs2, web-rs3, web-rs4, web-rs5 외 3개)"
                    e.message!! shouldNotContain "web-rs6"
                }
            }
            When("블루그린이 HEALTHY 여도 이전 버전 ReplicaSet 이 남아 있으면") {
                val rs = RolloutFakes.ReplicaSets(mutableMapOf(ALPHA to listOf("web-old")))
                val f = Fixture(listOf(state(ALPHA)), replicaSets = rs)
                f.rollouts.observed[ALPHA] = ObservedRollout(target(ALPHA), view(DeliveryStrategy.BLUE_GREEN, RolloutPhase.HEALTHY))
                Then("409 ROLLOUT_SCALE_DOWN_PENDING, 쓰지 않는다") {
                    shouldThrow<RolloutScaleDownPendingException> { f.use.change(command(DeliveryStrategy.ROLLING)) }
                    f.definitions.commits.shouldBeEmpty()
                    f.definitions.proposed.shouldBeEmpty()
                }
            }
            When("여러 환경 중 한 환경만 정리 중이면") {
                val rs = RolloutFakes.ReplicaSets(mutableMapOf(ALPHA to emptyList(), BETA to listOf("web-aaaa")))
                val f = Fixture(listOf(state(ALPHA), state(BETA)), replicaSets = rs)
                f.rollouts.observed[ALPHA] = ObservedRollout(target(ALPHA), view(DeliveryStrategy.CANARY, RolloutPhase.HEALTHY))
                f.rollouts.observed[BETA] = ObservedRollout(target(BETA), view(DeliveryStrategy.CANARY, RolloutPhase.HEALTHY))
                Then("거부한다") {
                    shouldThrow<RolloutScaleDownPendingException> { f.use.change(command(DeliveryStrategy.ROLLING)) }
                }
            }
            When("롤링 전환인데 런타임 조회가 실패하면") {
                val rs = RolloutFakes.ReplicaSets(failure = 403)
                val f = Fixture(listOf(state(ALPHA)), replicaSets = rs)
                f.rollouts.observed[ALPHA] = ObservedRollout(target(ALPHA), view(DeliveryStrategy.CANARY, RolloutPhase.HEALTHY))
                Then("조용히 통과시키지 않고 ToolApiFailedException(502)") {
                    shouldThrow<ToolApiFailedException> { f.use.change(command(DeliveryStrategy.ROLLING)) }.message shouldStartWith
                        "runtime"
                    f.definitions.commits.shouldBeEmpty()
                }
            }
            When("앱이 없으면") {
                val f = Fixture(emptyList())
                Then("404") { shouldThrow<AppNotFoundException> { f.use.change(command(DeliveryStrategy.CANARY)) } }
            }
            When("GitOps 저장소 쓰기가 실패하면") {
                val f = Fixture(listOf(state(ALPHA)))
                f.definitions.writeFailure = 409
                Then("역할 source-control 로 502") {
                    shouldThrow<ToolApiFailedException> { f.use.change(command(DeliveryStrategy.CANARY)) }.message shouldBe
                        "source-control 호출에 실패했습니다 (HTTP 409)"
                }
            }
        }

        Given("차트 버전 검사 (점진 배포는 telos-app 0.5.0 부터)") {
            When("app.yaml chart.version 이 0.4.0 이면") {
                val f = Fixture(listOf(state(ALPHA)))
                f.definitions.chart = "0.4.0"
                Then("카나리는 422 CHART_VERSION_UNSUPPORTED(현재·필요 버전), 롤링은 검사하지 않는다") {
                    shouldThrow<ChartVersionUnsupportedException> { f.use.change(command(DeliveryStrategy.CANARY)) }.message!! shouldContain
                        "0.5.0 이상이 필요합니다 (현재 0.4.0)"
                    f.definitions.commits.shouldBeEmpty()
                    f.use.change(command(DeliveryStrategy.ROLLING)).mode shouldBe StrategyChangeMode.COMMIT
                }
            }
            When("0.5.0 이나 0.10.0 이면") {
                Then("허용한다 (semver 비교)") {
                    listOf("0.5.0", "0.10.0").forEach { v ->
                        val f = Fixture(listOf(state(ALPHA)))
                        f.definitions.chart = v
                        f.use.change(command(DeliveryStrategy.BLUE_GREEN)).mode shouldBe StrategyChangeMode.COMMIT
                    }
                }
            }
            When("점진 → 롤링 1단계(detach)인데 차트가 0.4.0 이면") {
                val f = Fixture(listOf(state(ALPHA)))
                f.rollouts.observed[ALPHA] = ObservedRollout(target(ALPHA), view(DeliveryStrategy.CANARY, RolloutPhase.HEALTHY))
                f.definitions.chart = "0.4.0"
                Then("detach 도 0.5.0 값이라 거부한다") {
                    shouldThrow<ChartVersionUnsupportedException> { f.use.change(command(DeliveryStrategy.ROLLING)) }
                }
            }
            When("버전이 없으면") {
                val f = Fixture(listOf(state(ALPHA)))
                f.definitions.chart = null
                Then("알 수 없음으로 422") {
                    shouldThrow<ChartVersionUnsupportedException> { f.use.change(command(DeliveryStrategy.CANARY)) }.message!! shouldContain
                        "현재 알 수 없음"
                }
            }
            When("app.yaml 읽기가 실패하면") {
                val f = Fixture(listOf(state(ALPHA)))
                f.definitions.chartFailure = 503
                Then("역할 source-control 로 502") {
                    shouldThrow<ToolApiFailedException> { f.use.change(command(DeliveryStrategy.CANARY)) }.message shouldBe
                        "source-control 호출에 실패했습니다 (HTTP 503)"
                }
            }
        }

        Given("인가 환경") {
            When("앱의 자동 배포 환경 라벨이 beta 에 있으면") {
                val f = Fixture(listOf(state(ALPHA, deployEnv = false), state(BETA, deployEnv = true)))
                Then("beta") { f.use.configureEnvironment(TEAM, WEB) shouldBe EnvironmentId("beta") }
            }
            When("앱이 없으면") {
                val f = Fixture(emptyList())
                Then("설정 기본값 alpha (없는 앱도 인가를 먼저 한다)") {
                    f.use.configureEnvironment(TEAM, AppName("nope")) shouldBe EnvironmentId("alpha")
                }
            }
        }
    })
