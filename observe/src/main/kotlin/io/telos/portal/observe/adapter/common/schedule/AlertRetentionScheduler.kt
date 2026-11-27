package io.telos.portal.observe.adapter.common.schedule

import io.telos.portal.observe.ObserveEnabled
import io.telos.portal.observe.application.port.inbound.alert.PurgeAlertsInPort
import org.slf4j.LoggerFactory
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component

/** 알림 정리 (하루 한 번). 실패해도 다음 날 다시 한다 */
@Component
@ObserveEnabled
class AlertRetentionScheduler(
    private val purge: PurgeAlertsInPort,
) {
    @Scheduled(initialDelayString = "\${telos.portal.observe.retention.initial-delay:7m}", fixedDelayString = "P1D")
    fun run() {
        try {
            purge.purge()
        } catch (
            @Suppress("TooGenericExceptionCaught") e: RuntimeException,
        ) {
            log.warn("알림 정리 실패 error={}", e.javaClass.name)
        }
    }

    private companion object {
        val log = LoggerFactory.getLogger(AlertRetentionScheduler::class.java)
    }
}
