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
import io.telos.portal.delivery.domain.model.DeliveryFixtures
import io.telos.portal.delivery.domain.model.DeliveryFixtures.KEY
import io.telos.portal.delivery.domain.model.DeliveryFixtures.then
import io.telos.portal.delivery.domain.model.DeliveryRecord
import io.telos.portal.delivery.domain.model.DeliveryStatus
import java.time.Clock
import java.time.ZoneOffset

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
