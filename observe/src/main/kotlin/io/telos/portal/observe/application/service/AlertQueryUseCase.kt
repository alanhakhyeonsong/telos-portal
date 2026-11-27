package io.telos.portal.observe.application.service

import io.telos.portal.observe.ObserveEnabled
import io.telos.portal.observe.application.port.inbound.alert.AlertPage
import io.telos.portal.observe.application.port.inbound.alert.AlertQueryInPort
import io.telos.portal.observe.application.port.inbound.alert.AppAlertQuery
import io.telos.portal.observe.application.port.inbound.alert.PlatformAlertQuery
import io.telos.portal.observe.application.port.outbound.alert.AlertCursor
import io.telos.portal.observe.application.port.outbound.alert.AlertListQuery
import io.telos.portal.observe.application.port.outbound.alert.AlertStoreOutPort
import io.telos.portal.observe.domain.model.Alert
import org.springframework.stereotype.Service

/** 저장된 알림 목록. 하나 더 읽어 다음 쪽을 판정한다(전체 개수는 세지 않는다) */
@Service
@ObserveEnabled
class AlertQueryUseCase(
    private val store: AlertStoreOutPort,
) : AlertQueryInPort {
    override fun appAlerts(query: AppAlertQuery): AlertPage =
        page(
            AlertListQuery(
                cluster = query.scope.environment.value,
                namespace = query.scope.namespace,
                platformOnly = false,
                status = query.status,
                from = query.from,
                to = query.to,
                limit = query.limit + 1,
                after = query.after,
            ),
            query.limit,
        )

    override fun platformAlerts(query: PlatformAlertQuery): AlertPage =
        page(
            AlertListQuery(
                cluster = query.cluster,
                namespace = null,
                platformOnly = true,
                status = query.status,
                from = null,
                to = null,
                limit = query.limit + 1,
                after = query.after,
            ),
            query.limit,
        )

    private fun page(
        q: AlertListQuery,
        limit: Int,
    ): AlertPage {
        val rows = store.list(q)
        val items = rows.take(limit)
        val next = if (rows.size > limit) items.last().let(::cursor) else null
        return AlertPage(items, next)
    }

    private fun cursor(a: Alert) = AlertCursor(a.key.startsAt, a.key.fingerprint)
}
