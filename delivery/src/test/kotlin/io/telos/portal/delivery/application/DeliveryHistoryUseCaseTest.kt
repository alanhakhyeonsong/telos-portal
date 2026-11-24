package io.telos.portal.delivery.application

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import io.telos.portal.delivery.application.port.inbound.history.ListDeliveriesQuery
import io.telos.portal.delivery.application.port.outbound.record.DeliveryRecordOutPort
import io.telos.portal.delivery.application.service.DeliveryHistoryUseCase
import io.telos.portal.delivery.domain.exception.DeliveryNotFoundException
import io.telos.portal.delivery.domain.model.DeliveryFixtures
import io.telos.portal.delivery.domain.model.DeliveryFixtures.KEY
import io.telos.portal.delivery.domain.model.DeliveryFixtures.SCOPE

/** 다음 쪽 판정은 하나 더 읽어서 한다 */
class DeliveryHistoryUseCaseTest :
    BehaviorSpec({
        val rows = List(3) { DeliveryFixtures.open() }

        Given("범위에 기록이 3개 있다") {
            val records = mockk<DeliveryRecordOutPort>()
            val useCase = DeliveryHistoryUseCase(records)

            When("limit 2 로 첫 쪽을 읽으면") {
                every { records.list(SCOPE, 3, null) } returns rows
                val page = useCase.list(ListDeliveriesQuery(SCOPE, 2, null))
                Then("2개와 마지막 항목 위치를 다음 커서로 준다") {
                    page.items shouldBe rows.take(2)
                    page.next shouldBe rows[1].cursor
                }
            }

            When("limit 3 으로 읽으면") {
                every { records.list(SCOPE, 4, null) } returns rows
                val page = useCase.list(ListDeliveriesQuery(SCOPE, 3, null))
                Then("마지막 쪽이라 다음 커서가 없다") {
                    page.items.size shouldBe 3
                    page.next.shouldBeNull()
                }
            }
        }

        Given("기록이 없다") {
            val records = mockk<DeliveryRecordOutPort>()
            every { records.list(SCOPE, 21, null) } returns emptyList()
            every { records.find(KEY) } returns null
            val useCase = DeliveryHistoryUseCase(records)

            When("목록을 읽으면") {
                val page = useCase.list(ListDeliveriesQuery(SCOPE, 20, null))
                Then("빈 목록이다") {
                    page.items shouldBe emptyList()
                    page.next.shouldBeNull()
                }
            }
            When("하나를 읽으면") {
                Then("DeliveryNotFoundException") { shouldThrow<DeliveryNotFoundException> { useCase.get(KEY) } }
            }
            When("limit 이 범위 밖이면") {
                Then("질의를 만들 수 없다") {
                    shouldThrow<IllegalArgumentException> { ListDeliveriesQuery(SCOPE, 0, null) }
                    shouldThrow<IllegalArgumentException> { ListDeliveriesQuery(SCOPE, 101, null) }
                }
            }
        }
    })
