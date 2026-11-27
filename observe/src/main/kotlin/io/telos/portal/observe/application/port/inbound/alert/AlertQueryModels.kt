package io.telos.portal.observe.application.port.inbound.alert

import io.telos.portal.observe.application.port.outbound.alert.AlertCursor
import io.telos.portal.observe.domain.model.Alert
import io.telos.portal.observe.domain.model.AlertStatus
import io.telos.portal.observe.domain.model.ObserveScope
import java.time.Instant

data class AppAlertQuery(
    val scope: ObserveScope,
    val status: AlertStatus?,
    val from: Instant?,
    val to: Instant?,
    val limit: Int,
    val after: AlertCursor?,
)

data class PlatformAlertQuery(
    val cluster: String?,
    val status: AlertStatus?,
    val limit: Int,
    val after: AlertCursor?,
)

data class AlertPage(
    val items: List<Alert>,
    /** 마지막 쪽이면 null */
    val next: AlertCursor?,
)
