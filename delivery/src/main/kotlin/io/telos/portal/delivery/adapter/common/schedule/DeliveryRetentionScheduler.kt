package io.telos.portal.delivery.adapter.common.schedule

import io.telos.portal.delivery.DeliveryEnabled
import io.telos.portal.delivery.application.port.inbound.retention.PurgeDeliveriesInPort
import org.slf4j.LoggerFactory
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component

/** 배포 기록 정리 (하루 한 번). 실패해도 다음 날 다시 한다 */
@Component
@DeliveryEnabled
class DeliveryRetentionScheduler(
    private val purge: PurgeDeliveriesInPort,
) {
    @Scheduled(initialDelayString = "\${telos.portal.delivery.retention.initial-delay:5m}", fixedDelayString = "P1D")
    fun run() {
        try {
            purge.purge()
        } catch (
            @Suppress("TooGenericExceptionCaught") e: RuntimeException,
        ) {
            log.warn("배포 기록 정리 실패 error={}", e.javaClass.name)
        }
    }

    private companion object {
        val log = LoggerFactory.getLogger(DeliveryRetentionScheduler::class.java)
    }
}
