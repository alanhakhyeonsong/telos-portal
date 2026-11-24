package io.telos.portal.delivery.application

import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.shouldBe
import io.telos.portal.delivery.application.service.PurgeDeliveriesUseCase
import io.telos.portal.delivery.application.service.support.RetentionSettings
import io.telos.portal.delivery.domain.model.BuildStarted
import io.telos.portal.delivery.domain.model.CommitSha
import io.telos.portal.delivery.domain.model.DeliveryFixtures
import io.telos.portal.delivery.domain.model.DeliveryFixtures.SCOPE
import io.telos.portal.delivery.domain.model.DeliveryFixtures.then
import io.telos.portal.delivery.domain.model.DeliveryKey
import io.telos.portal.delivery.domain.model.DeliveryRecord
import io.telos.portal.delivery.domain.model.DeliveryStatus
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.util.UUID

/** 보관 1년, 앱·환경별 최근 DEPLOYED 는 기간과 관계없이 남긴다 (2026-11-24 사용자 결정) */
class PurgeDeliveriesUseCaseTest :
    BehaviorSpec({
        val now = Instant.parse("2026-11-24T00:00:00Z")
        val clock = Clock.fixed(now, ZoneOffset.UTC)

        fun record(
            i: Int,
            seen: Instant,
            deployed: Boolean,
        ): DeliveryRecord {
            val r =
                DeliveryRecord.open(
                    UUID.randomUUID(),
                    DeliveryKey(SCOPE, CommitSha(i.toString(16).padStart(40, '0'))),
                    BuildStarted(1, seen),
                    seen,
                )!!
            return if (deployed) r.then(DeliveryFixtures.finished(), DeliveryFixtures.applied(), DeliveryFixtures.sync()) else r
        }

        Given("1년 넘은 기록(DEPLOYED 3개, 진행 기록 1개)과 1년 안 기록이 있다") {
            val records = MemoryRecords()
            val old = Instant.parse("2025-11-23T23:59:59Z")
            (1..3).forEach { records.put(record(it, old.minusSeconds(it.toLong()), deployed = true)) }
            records.put(record(4, old, deployed = false))
            records.put(record(5, Instant.parse("2025-11-24T00:00:00Z"), deployed = false))
            val purge = PurgeDeliveriesUseCase(records, RetentionSettings(12, 2), clock)

            When("정리하면") {
                val purged = purge.purge()
                Then("최근 DEPLOYED 2개와 1년 경계(같은 시각 포함) 안 기록은 남고 나머지를 지운다") {
                    purged shouldBe 2
                    records.size() shouldBe 3
                    records.status(CommitSha(1.toString(16).padStart(40, '0'))) shouldBe DeliveryStatus.DEPLOYED
                    records.status(CommitSha(3.toString(16).padStart(40, '0'))) shouldBe null
                    records.status(CommitSha(5.toString(16).padStart(40, '0'))) shouldBe DeliveryStatus.BUILDING
                }
            }
        }
    })
