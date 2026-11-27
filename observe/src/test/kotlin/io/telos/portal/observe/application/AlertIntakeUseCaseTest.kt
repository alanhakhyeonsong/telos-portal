package io.telos.portal.observe.application

import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import io.telos.portal.observe.application.port.inbound.alert.ReceiveAlertsCommand
import io.telos.portal.observe.application.port.inbound.alert.ReceivedAlert
import io.telos.portal.observe.application.port.outbound.alert.AlertStoreOutPort
import io.telos.portal.observe.application.service.AlertIntakeUseCase
import io.telos.portal.observe.application.service.PurgeAlertsUseCase
import io.telos.portal.observe.domain.model.Alert
import io.telos.portal.observe.domain.model.AlertStatus
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

class AlertIntakeUseCaseTest :
    BehaviorSpec({
        val now = Instant.parse("2026-11-27T02:00:00Z")
        val clock = Clock.fixed(now, ZoneOffset.UTC)
        val start = Instant.parse("2026-11-27T01:00:00Z")

        fun received(
            fingerprint: String = "0123456789abcdef",
            status: String = "firing",
            name: String = "KubePodCrashLooping",
        ) = ReceivedAlert(fingerprint, status, start, null, mapOf("alertname" to name), null)

        Given("Alertmanager 묶음에 정상 알림과 형식이 틀린 알림이 섞여 있다") {
            val store = mockk<AlertStoreOutPort>()
            val saved = slot<List<Alert>>()
            every { store.upsert(capture(saved), now) } answers { saved.captured.size }
            val useCase = AlertIntakeUseCase(store, clock)

            When("받으면") {
                val result =
                    useCase.receive(
                        ReceiveAlertsCommand(listOf(received(), received(fingerprint = "bad"), received(fingerprint = "fedcba9876543210"))),
                    )

                Then("틀린 것만 건너뛰고 나머지를 받은 시각으로 저장한다") {
                    result.stored shouldBe 2
                    result.skipped shouldBe 1
                    saved.captured shouldHaveSize 2
                }
            }
        }

        Given("같은 알림이 한 묶음에 두 번(울림, 해소) 들어 있다") {
            val store = mockk<AlertStoreOutPort>()
            val saved = slot<List<Alert>>()
            every { store.upsert(capture(saved), now) } answers { saved.captured.size }
            val useCase = AlertIntakeUseCase(store, clock)

            When("받으면") {
                useCase.receive(ReceiveAlertsCommand(listOf(received(), received(status = "resolved"))))

                Then("뒤의 것 하나만 저장한다") {
                    saved.captured shouldHaveSize 1
                    saved.captured.single().status shouldBe AlertStatus.RESOLVED
                }
            }
        }

        Given("모든 알림이 형식 오류다") {
            val store = mockk<AlertStoreOutPort>()
            val useCase = AlertIntakeUseCase(store, clock)

            When("받으면") {
                val result = useCase.receive(ReceiveAlertsCommand(listOf(received(fingerprint = ""))))

                Then("저장소를 부르지 않는다") {
                    result.stored shouldBe 0
                    verify(exactly = 0) { store.upsert(any(), any()) }
                }
            }
        }

        Given("보관 정리") {
            val store = mockk<AlertStoreOutPort>()
            every { store.purge(any()) } returns 3
            val useCase = PurgeAlertsUseCase(store, clock)

            When("정리하면") {
                val purged = useCase.purge()

                Then("30일 전보다 오래 받지 않은 알림을 지운다") {
                    purged shouldBe 3
                    verify { store.purge(Instant.parse("2026-10-28T02:00:00Z")) }
                }
            }
        }
    })
