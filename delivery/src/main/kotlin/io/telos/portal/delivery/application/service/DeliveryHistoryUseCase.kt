package io.telos.portal.delivery.application.service

import io.telos.portal.delivery.DeliveryEnabled
import io.telos.portal.delivery.application.port.inbound.history.DeliveryHistoryInPort
import io.telos.portal.delivery.application.port.inbound.history.DeliveryPageResult
import io.telos.portal.delivery.application.port.inbound.history.ListDeliveriesQuery
import io.telos.portal.delivery.application.port.outbound.record.DeliveryRecordOutPort
import io.telos.portal.delivery.domain.exception.DeliveryNotFoundException
import io.telos.portal.delivery.domain.model.DeliveryKey
import io.telos.portal.delivery.domain.model.DeliveryRecord
import org.springframework.stereotype.Service

/** 배포 기록 조회. 다음 쪽이 있는지는 하나 더 읽어서 안다(전체 개수를 세지 않는다, ADR 0023) */
@Service
@DeliveryEnabled
class DeliveryHistoryUseCase(
    private val records: DeliveryRecordOutPort,
) : DeliveryHistoryInPort {
    override fun list(query: ListDeliveriesQuery): DeliveryPageResult {
        val rows = records.list(query.scope, query.limit + 1, query.after)
        val items = rows.take(query.limit)
        return DeliveryPageResult(items, if (rows.size > query.limit) items.last().cursor else null)
    }

    override fun get(key: DeliveryKey): DeliveryRecord = records.find(key) ?: throw DeliveryNotFoundException()
}
