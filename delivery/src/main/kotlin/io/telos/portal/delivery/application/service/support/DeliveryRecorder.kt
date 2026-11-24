package io.telos.portal.delivery.application.service.support

import io.telos.portal.delivery.DeliveryEnabled
import io.telos.portal.delivery.application.port.inbound.observe.ObserveOutcome
import io.telos.portal.delivery.application.port.outbound.record.DeliveryRecordOutPort
import io.telos.portal.delivery.domain.exception.ConcurrentUpdateException
import io.telos.portal.delivery.domain.model.DeliveryKey
import io.telos.portal.delivery.domain.model.DeliveryObservation
import io.telos.portal.delivery.domain.model.DeliveryRecord
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component
import java.time.Clock
import java.util.UUID

/**
 * 관찰 하나를 기록에 반영한다 (이벤트 수신과 주기 조회가 함께 쓴다). 상태 규칙은 DeliveryRecord 가 정하고, 여기서는 읽기 → 반영 → 조건부 저장을 한다.
 * 같은 기록을 동시에 고치면 저장이 겹친다. 다시 읽어 MAX_ATTEMPTS 번까지 시도하고, 그래도 겹치면 ConcurrentUpdateException
 */
@Component
@DeliveryEnabled
class DeliveryRecorder(
    private val records: DeliveryRecordOutPort,
    private val clock: Clock = Clock.systemUTC(),
) {
    fun record(
        key: DeliveryKey,
        observation: DeliveryObservation,
    ): ObserveOutcome {
        repeat(MAX_ATTEMPTS) {
            val current = records.find(key)
            if (current == null) {
                val opened = DeliveryRecord.open(UUID.randomUUID(), key, observation, clock.instant()) ?: return ignored(key, observation)
                if (records.insert(opened)) return changed(ObserveOutcome.CREATED, opened)
            } else {
                val next = current.apply(observation, clock.instant()) ?: return ignored(key, observation)
                if (records.update(next, current.version)) return changed(ObserveOutcome.ADVANCED, next)
            }
        }
        log.warn("배포 기록 동시 갱신 재시도 초과 key={} attempts={}", key, MAX_ATTEMPTS)
        throw ConcurrentUpdateException()
    }

    private fun changed(
        outcome: ObserveOutcome,
        record: DeliveryRecord,
    ): ObserveOutcome {
        log.info("배포 기록 {} key={} status={}", outcome, record.key, record.status)
        return outcome
    }

    private fun ignored(
        key: DeliveryKey,
        observation: DeliveryObservation,
    ): ObserveOutcome {
        log.debug("배포 기록 관찰 무시 key={} observation={}", key, observation.javaClass.simpleName)
        return ObserveOutcome.IGNORED
    }

    private companion object {
        val log = LoggerFactory.getLogger(DeliveryRecorder::class.java)
        const val MAX_ATTEMPTS = 3
    }
}
