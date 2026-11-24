package io.telos.portal.delivery.application.service

import io.telos.portal.delivery.DeliveryEnabled
import io.telos.portal.delivery.application.port.inbound.retention.PurgeDeliveriesInPort
import io.telos.portal.delivery.application.port.outbound.record.DeliveryRecordOutPort
import io.telos.portal.delivery.application.service.support.RetentionSettings
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import java.time.Clock
import java.time.ZoneOffset

/** 보관 기간(처음 본 시각 기준, UTC 달력 월)이 지난 기록 정리. 롤백 대상이 되는 최근 DEPLOYED 는 남긴다 */
@Service
@DeliveryEnabled
class PurgeDeliveriesUseCase(
    private val records: DeliveryRecordOutPort,
    private val settings: RetentionSettings,
    private val clock: Clock = Clock.systemUTC(),
) : PurgeDeliveriesInPort {
    override fun purge(): Int {
        val cutoff =
            clock
                .instant()
                .atZone(ZoneOffset.UTC)
                .minusMonths(settings.months)
                .toInstant()
        val purged = records.purge(cutoff, settings.keepDeployed)
        if (purged > 0) log.info("배포 기록 정리 cutoff={} purged={}", cutoff, purged)
        return purged
    }

    private companion object {
        val log = LoggerFactory.getLogger(PurgeDeliveriesUseCase::class.java)
    }
}
