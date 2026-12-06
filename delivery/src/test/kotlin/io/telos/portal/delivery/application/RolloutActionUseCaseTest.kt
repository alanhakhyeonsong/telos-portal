package io.telos.portal.delivery.application

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.telos.portal.delivery.application.RolloutFakes.ALPHA
import io.telos.portal.delivery.application.RolloutFakes.target
import io.telos.portal.delivery.application.RolloutFakes.view
import io.telos.portal.delivery.application.port.inbound.rollout.RolloutActionCommand
import io.telos.portal.delivery.application.port.outbound.rollout.ObservedRollout
import io.telos.portal.delivery.application.service.RolloutActionUseCase
import io.telos.portal.delivery.application.service.support.RollbackPlanner
import io.telos.portal.delivery.domain.exception.AppNotFoundException
import io.telos.portal.delivery.domain.exception.RolloutStateConflictException
import io.telos.portal.delivery.domain.exception.ToolApiFailedException
import io.telos.portal.delivery.domain.exception.ToolsDisabledException
import io.telos.portal.delivery.domain.model.CommitSha
import io.telos.portal.delivery.domain.model.DeliveryKey
import io.telos.portal.delivery.domain.model.DeliveryRecord
import io.telos.portal.delivery.domain.model.DeliveryStrategy
import io.telos.portal.delivery.domain.model.GitOpsApplied
import io.telos.portal.delivery.domain.model.HealthStatus
import io.telos.portal.delivery.domain.model.RolloutAction
import io.telos.portal.delivery.domain.model.RolloutPhase
import io.telos.portal.delivery.domain.model.RolloutView
import io.telos.portal.delivery.domain.model.SyncObserved
import io.telos.portal.delivery.domain.model.SyncStatus
import java.time.Instant
import java.util.UUID

/** Rollout 진행·전환·중단: 상태 검사 409, 조회로 얻은 위치로만 액션, 중단 뒤 롤백 제안 (PD-D8) */
class RolloutActionUseCaseTest :
    BehaviorSpec({
        val stable = CommitSha("1".repeat(40))
        val older = CommitSha("0".repeat(40))
        val canary = CommitSha("2".repeat(40))
        val t0 = Instant.parse("2026-11-30T01:00:00Z")

        fun deployed(
            sha: CommitSha,
            gitops: Char,
            at: Instant,
        ) = DeliveryRecord
            .open(UUID.randomUUID(), DeliveryKey(ALPHA, sha), GitOpsApplied(CommitSha(gitops.toString().repeat(40)), at), at)!!
            .apply(SyncObserved(CommitSha(gitops.toString().repeat(40)), SyncStatus.SYNCED, HealthStatus.HEALTHY, false, at), at)!!

        fun setup(observed: RolloutView?): Triple<RolloutActionUseCase, RolloutFakes.Rollouts, RolloutFakes.Actions> {
            val rollouts = RolloutFakes.Rollouts()
            if (observed != null) {
                rollouts.observed[ALPHA] = ObservedRollout(if (observed.strategy.progressive) target(ALPHA) else null, observed)
            }
            val actions = RolloutFakes.Actions()
            val records = MemoryRecords()
            records.insert(deployed(older, 'a', t0))
            records.insert(deployed(stable, 'b', t0.plusSeconds(600)))
            // 카나리 커밋은 GitOps 에 반영됐고 아직 정지 중이다(GITOPS_APPLIED)
            records.insert(
                DeliveryRecord.open(
                    UUID.randomUUID(),
                    DeliveryKey(ALPHA, canary),
                    GitOpsApplied(CommitSha("c".repeat(40)), t0.plusSeconds(1200)),
                    t0.plusSeconds(1200),
                )!!,
            )
            return Triple(RolloutActionUseCase(rollouts, actions, records, RollbackPlanner()), rollouts, actions)
        }

        fun command(action: RolloutAction) = RolloutActionCommand(ALPHA, action, "dev", "trace-1")

        Given("카나리가 정지했다") {
            When("다음 단계로 진행하면") {
                val (use, rollouts, actions) = setup(view(DeliveryStrategy.CANARY, RolloutPhase.PAUSED))
                rollouts.next[ALPHA] = ObservedRollout(target(ALPHA), view(DeliveryStrategy.CANARY, RolloutPhase.PROGRESSING))
                val r = use.act(command(RolloutAction.ADVANCE))
                Then("조회로 얻은 위치에 resume 을 보내고 전·후 상태를 준다. 롤백 제안은 없다") {
                    actions.calls shouldBe listOf(target(ALPHA) to "resume")
                    r.phaseBefore shouldBe RolloutPhase.PAUSED
                    r.phaseAfter shouldBe RolloutPhase.PROGRESSING
                    r.rollbackSuggested shouldBe false
                    r.rollbackTarget.shouldBeNull()
                }
            }
            When("중단하면") {
                val (use, _, actions) = setup(view(DeliveryStrategy.CANARY, RolloutPhase.PAUSED))
                val r = use.act(command(RolloutAction.ABORT))
                Then("abort 를 보내고 롤백(Git 되돌리기)을 제안한다. 대상은 중단한 커밋 앞의 지금 배포다") {
                    actions.calls.single().second shouldBe "abort"
                    r.rollbackSuggested shouldBe true
                    r.rollbackTarget?.commitSha shouldBe stable
                }
            }
        }

        Given("블루그린이 전환을 기다린다") {
            When("전환하면") {
                val (use, _, actions) = setup(view(DeliveryStrategy.BLUE_GREEN, RolloutPhase.PAUSED))
                use.act(command(RolloutAction.PROMOTE_FULL))
                Then("promote-full") { actions.calls.single().second shouldBe "promote-full" }
            }
            When("다음 단계(카나리 전용)를 요청하면") {
                val (use, _, actions) = setup(view(DeliveryStrategy.BLUE_GREEN, RolloutPhase.PAUSED))
                Then("409 ROLLOUT_STATE_CONFLICT 이고 액션을 보내지 않는다") {
                    shouldThrow<RolloutStateConflictException> { use.act(command(RolloutAction.ADVANCE)) }.message!! shouldContain
                        "BLUE_GREEN"
                    actions.calls.shouldBeEmpty()
                }
            }
        }

        Given("Rollout 이 없는 롤링 앱") {
            val (use, _, actions) = setup(RolloutView.rolling())
            When("중단하면") {
                Then("409 이고 액션을 보내지 않는다") {
                    shouldThrow<RolloutStateConflictException> { use.act(command(RolloutAction.ABORT)) }
                    actions.calls.shouldBeEmpty()
                }
            }
        }

        Given("실패하는 경우") {
            When("액션 계정이 없으면") {
                val (use, _, actions) = setup(view(DeliveryStrategy.CANARY, RolloutPhase.PAUSED))
                actions.available = false
                Then("503 TOOLS_DISABLED") { shouldThrow<ToolsDisabledException> { use.act(command(RolloutAction.ADVANCE)) } }
            }
            When("Application 이 없으면") {
                val (use, _, _) = setup(null)
                Then("404") { shouldThrow<AppNotFoundException> { use.act(command(RolloutAction.ADVANCE)) } }
            }
            When("액션이 거부되면(Rollout 사라짐·권한 밖)") {
                val (use, _, actions) = setup(view(DeliveryStrategy.CANARY, RolloutPhase.PAUSED))
                actions.result = false
                Then("409") { shouldThrow<RolloutStateConflictException> { use.act(command(RolloutAction.ADVANCE)) } }
            }
            When("상태 조회가 실패하면") {
                val (use, rollouts, _) = setup(view(DeliveryStrategy.CANARY, RolloutPhase.PAUSED))
                rollouts.failure = 500
                Then("역할 gitops-cd 로 502") { shouldThrow<ToolApiFailedException> { use.act(command(RolloutAction.ABORT)) } }
            }
        }
    })
