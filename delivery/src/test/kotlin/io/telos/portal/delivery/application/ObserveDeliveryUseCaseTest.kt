package io.telos.portal.delivery.application

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import io.telos.portal.delivery.application.port.inbound.observe.ObserveDeliveryCommand
import io.telos.portal.delivery.application.port.inbound.observe.ObserveOutcome
import io.telos.portal.delivery.application.port.outbound.record.DeliveryRecordOutPort
import io.telos.portal.delivery.application.service.ObserveDeliveryUseCase
import io.telos.portal.delivery.application.service.support.DeliveryRecorder
import io.telos.portal.delivery.domain.exception.ConcurrentUpdateException
import io.telos.portal.delivery.domain.model.CommitSha
import io.telos.portal.delivery.domain.model.DeliveryFixtures
import io.telos.portal.delivery.domain.model.DeliveryFixtures.KEY
import io.telos.portal.delivery.domain.model.DeliveryFixtures.then
import io.telos.portal.delivery.domain.model.DeliveryKey
import io.telos.portal.delivery.domain.model.DeliveryRecord
import io.telos.portal.delivery.domain.model.DeliveryStatus
import io.telos.portal.delivery.domain.model.GitOpsApplied
import io.telos.portal.delivery.domain.model.HealthStatus
import io.telos.portal.delivery.domain.model.SyncObserved
import io.telos.portal.delivery.domain.model.SyncStatus
import java.time.Clock
import java.time.ZoneOffset
import java.util.UUID

/** OutPort(기록 저장소)만 목으로 두고 DeliveryRecorder(service/support)는 실제 것을 쓴다 (CLAUDE.md §7 시험 지침) */
class ObserveDeliveryUseCaseTest :
    BehaviorSpec({
        val clock = Clock.fixed(DeliveryFixtures.at(10), ZoneOffset.UTC)

        Given("기록이 없다") {
            val records = mockk<DeliveryRecordOutPort>()
            every { records.find(KEY) } returns null
            every { records.latest(KEY.scope, KEY.commitSha) } returns null
            val useCase = ObserveDeliveryUseCase(DeliveryRecorder(records, clock))

            When("빌드 시작을 관찰하면") {
                val saved = slot<DeliveryRecord>()
                every { records.insert(capture(saved)) } returns true
                val outcome = useCase.observe(ObserveDeliveryCommand(KEY, DeliveryFixtures.started()))
                Then("BUILDING 기록을 연다") {
                    outcome shouldBe ObserveOutcome.CREATED
                    saved.captured.status shouldBe DeliveryStatus.BUILDING
                    saved.captured.firstSeenAt shouldBe DeliveryFixtures.at(10)
                }
            }
        }

        Given("기록이 없고 동기화 관찰이 먼저 왔다") {
            val records = mockk<DeliveryRecordOutPort>()
            every { records.find(KEY) } returns null
            every { records.latest(KEY.scope, KEY.commitSha) } returns null
            val useCase = ObserveDeliveryUseCase(DeliveryRecorder(records, clock))

            When("반영하면") {
                val outcome = useCase.observe(ObserveDeliveryCommand(KEY, DeliveryFixtures.sync()))
                Then("기록을 열지 않고 무시한다") {
                    outcome shouldBe ObserveOutcome.IGNORED
                    verify(exactly = 0) { records.insert(any()) }
                }
            }
        }

        Given("다른 요청이 같은 키를 먼저 열었다") {
            val records = mockk<DeliveryRecordOutPort>()
            val existing = DeliveryFixtures.open()
            every { records.find(KEY) } returnsMany listOf(null, existing)
            every { records.latest(KEY.scope, KEY.commitSha) } returns null
            every { records.insert(any()) } returns false
            every { records.update(any(), existing.version) } returns true
            val useCase = ObserveDeliveryUseCase(DeliveryRecorder(records, clock))

            When("빌드 성공을 관찰하면") {
                val outcome = useCase.observe(ObserveDeliveryCommand(KEY, DeliveryFixtures.finished()))
                Then("다시 읽어 그 기록을 앞으로 보낸다") {
                    outcome shouldBe ObserveOutcome.ADVANCED
                    verify { records.update(match { it.status == DeliveryStatus.CI_SUCCEEDED && it.id == existing.id }, 0) }
                }
            }
        }

        Given("DEPLOYED 기록이 있다") {
            val records = mockk<DeliveryRecordOutPort>()
            val deployed = DeliveryFixtures.open().then(DeliveryFixtures.finished(), DeliveryFixtures.applied(), DeliveryFixtures.sync())
            every { records.find(KEY) } returns deployed
            val useCase = ObserveDeliveryUseCase(DeliveryRecorder(records, clock))

            When("늦게 온 빌드 시작을 관찰하면") {
                val outcome = useCase.observe(ObserveDeliveryCommand(KEY, DeliveryFixtures.started()))
                Then("무시하고 저장하지 않는다") {
                    outcome shouldBe ObserveOutcome.IGNORED
                    verify(exactly = 0) { records.update(any(), any()) }
                }
            }
        }

        Given("빌드 17(앞)과 18(지금 배포)이 DEPLOYED 다 (재동기화 대기, lessons-log 2026-12-06)") {
            fun deployed(
                key: DeliveryKey,
                gitops: Char,
                minute: Long,
            ): DeliveryRecord {
                val revision = CommitSha(gitops.toString().repeat(40))
                val opened =
                    DeliveryRecord.open(
                        UUID.randomUUID(),
                        key,
                        GitOpsApplied(revision, DeliveryFixtures.at(minute)),
                        DeliveryFixtures.at(minute),
                    )!!
                return opened.apply(
                    SyncObserved(revision, SyncStatus.SYNCED, HealthStatus.HEALTHY, false, DeliveryFixtures.at(minute)),
                    DeliveryFixtures.at(minute),
                )!!
            }
            val b17 = DeliveryKey(KEY.scope, CommitSha("7".repeat(40)), 17)
            val b18 = DeliveryKey(KEY.scope, CommitSha("8".repeat(40)), 18)
            val newRevision = CommitSha("9".repeat(40))

            fun records() =
                MemoryRecords().apply {
                    insert(deployed(b17, 'e', 1))
                    insert(deployed(b18, 'f', 3))
                }

            fun paused(minute: Long) =
                SyncObserved(newRevision, SyncStatus.SYNCED, HealthStatus.SUSPENDED, false, DeliveryFixtures.at(minute))

            When("지금 배포(18)에 이미지와 무관한 커밋이 들어가 카나리가 정지하면") {
                val records = records()
                val outcome = ObserveDeliveryUseCase(DeliveryRecorder(records, clock)).observe(ObserveDeliveryCommand(b18, paused(5)))
                Then("재동기화 대기로 남기지 않는다. 지금 배포는 그대로 18 이다") {
                    outcome shouldBe ObserveOutcome.IGNORED
                    records.find(b18)!!.resyncPending shouldBe false
                    DeliveryRecord.current(listOfNotNull(records.find(b17), records.find(b18)))!!.key shouldBe b18
                }
            }

            When("17 로 되돌린 커밋이 카나리에서 정지하면") {
                val records = records()
                val useCase = ObserveDeliveryUseCase(DeliveryRecorder(records, clock))
                val outcome = useCase.observe(ObserveDeliveryCommand(b17, paused(5)))
                Then("17 이 재동기화 대기가 되고 지금 배포는 18 이다. 대기 중 중단(Degraded)도 반영한다") {
                    outcome shouldBe ObserveOutcome.ADVANCED
                    records.find(b17)!!.resyncPending shouldBe true
                    DeliveryRecord.current(listOfNotNull(records.find(b17), records.find(b18)))!!.key shouldBe b18
                    val aborted = SyncObserved(newRevision, SyncStatus.SYNCED, HealthStatus.DEGRADED, false, DeliveryFixtures.at(6))
                    useCase.observe(ObserveDeliveryCommand(b17, aborted)) shouldBe ObserveOutcome.ADVANCED
                    records.find(b17)!!.sync!!.health shouldBe HealthStatus.DEGRADED
                }
            }
        }

        Given("저장이 계속 다른 갱신과 겹친다") {
            val records = mockk<DeliveryRecordOutPort>()
            every { records.find(KEY) } returns DeliveryFixtures.open()
            every { records.update(any(), any()) } returns false
            val useCase = ObserveDeliveryUseCase(DeliveryRecorder(records, clock))

            When("관찰하면") {
                Then("세 번 시도한 뒤 ConcurrentUpdateException") {
                    shouldThrow<ConcurrentUpdateException> {
                        useCase.observe(ObserveDeliveryCommand(KEY, DeliveryFixtures.finished()))
                    }
                    verify(exactly = 3) { records.update(any(), any()) }
                }
            }
        }
    })
