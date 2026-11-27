package io.telos.portal.observe.application.service

import io.telos.portal.observe.ObserveEnabled
import io.telos.portal.observe.application.port.inbound.alert.PurgeAlertsInPort
import io.telos.portal.observe.application.port.outbound.alert.AlertStoreOutPort
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import java.time.Clock
import java.time.Duration

/** 30일 지난 알림 정리 (결정 M4: 관측 저장소 보관 기간과 같다) */
@Service
@ObserveEnabled
class PurgeAlertsUseCase(
    private val store: AlertStoreOutPort,
    private val clock: Clock = Clock.systemUTC(),
) : PurgeAlertsInPort {
    override fun purge(): Int {
        val cutoff = clock.instant().minus(RETENTION)
        val purged = store.purge(cutoff)
        if (purged > 0) log.info("알림 정리 cutoff={} purged={}", cutoff, purged)
        return purged
    }

    private companion object {
        val RETENTION: Duration = Duration.ofDays(30)
        val log = LoggerFactory.getLogger(PurgeAlertsUseCase::class.java)
    }
}
