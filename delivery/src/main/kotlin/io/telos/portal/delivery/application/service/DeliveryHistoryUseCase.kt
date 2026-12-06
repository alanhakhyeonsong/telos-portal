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

    override fun get(key: DeliveryKey): DeliveryRecord {
        // 빌드 번호를 밝히지 않으면 그 커밋의 가장 새 빌드 기록이다(기록 단위가 빌드가 되기 전의 커밋 주소를 그대로 쓸 수 있게, FX-D1)
        val record = if (key.buildNumber == null) records.latest(key.scope, key.commitSha) else records.find(key)
        return record ?: throw DeliveryNotFoundException()
    }
}
