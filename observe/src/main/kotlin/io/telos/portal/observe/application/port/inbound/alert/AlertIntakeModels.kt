package io.telos.portal.observe.application.port.inbound.alert

import java.time.Instant

/** Alertmanager 웹훅 알림 하나 (받은 그대로, 검사 전). 라벨·summary 는 저장 전에 허용 목록으로 걸러진다 */
data class ReceivedAlert(
    val fingerprint: String?,
    val status: String?,
    val startsAt: Instant?,
    val endsAt: Instant?,
    val labels: Map<String, String>,
    val summary: String?,
)

/** 웹훅 한 번에 받은 알림 묶음 */
data class ReceiveAlertsCommand(
    val alerts: List<ReceivedAlert>,
)

/** 저장한 수와 형식이 틀려 건너뛴 수 */
data class AlertIntakeResult(
    val stored: Int,
    val skipped: Int,
)
