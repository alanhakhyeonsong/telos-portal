package io.telos.portal.observe.application.port.outbound.alert

import io.telos.portal.observe.domain.model.Alert
import java.time.Instant

/** 알림 저장소 (포털 DB observe_alert) */
interface AlertStoreOutPort {
    /** 키(fingerprint, startsAt)로 넣거나 덮어쓴다. receivedAt 은 마지막으로 받은 시각이다. 처리한 행 수 */
    fun upsert(
        alerts: List<Alert>,
        receivedAt: Instant,
    ): Int

    /** 마지막으로 받은 시각이 cutoff 보다 앞선 알림을 지운다. 지운 수 */
    fun purge(cutoff: Instant): Int
}
