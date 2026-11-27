package io.telos.portal.observe.application.service

import io.telos.portal.observe.ObserveEnabled
import io.telos.portal.observe.application.port.inbound.alert.AlertIntakeInPort
import io.telos.portal.observe.application.port.inbound.alert.AlertIntakeResult
import io.telos.portal.observe.application.port.inbound.alert.ReceiveAlertsCommand
import io.telos.portal.observe.application.port.outbound.alert.AlertStoreOutPort
import io.telos.portal.observe.domain.model.Alert
import io.telos.portal.observe.domain.model.AlertKey
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import java.time.Clock

/** 알림 수신: 형식 검사·허용 목록(도메인 Alert.of) 뒤 저장한다. 같은 묶음 안의 같은 키는 뒤의 것을 쓴다 */
@Service
@ObserveEnabled
class AlertIntakeUseCase(
    private val store: AlertStoreOutPort,
    private val clock: Clock = Clock.systemUTC(),
) : AlertIntakeInPort {
    override fun receive(command: ReceiveAlertsCommand): AlertIntakeResult {
        val alerts =
            command.alerts
                .mapNotNull { Alert.of(AlertKey.of(it.fingerprint, it.startsAt), it.status, it.endsAt, it.labels, it.summary) }
                .associateBy { it.key }
                .values
                .toList()
        val skipped = command.alerts.size - alerts.size
        if (alerts.isNotEmpty()) store.upsert(alerts, clock.instant())
        if (skipped > 0) log.warn("알림 형식 오류로 건너뜀 received={} skipped={}", command.alerts.size, skipped)
        return AlertIntakeResult(alerts.size, skipped)
    }

    private companion object {
        val log = LoggerFactory.getLogger(AlertIntakeUseCase::class.java)
    }
}
