package io.telos.portal.delivery.application.port.inbound.history

import io.telos.portal.delivery.domain.model.DeliveryCursor
import io.telos.portal.delivery.domain.model.DeliveryRecord
import io.telos.portal.delivery.domain.model.DeliveryScope

/** 목록 질의. limit 은 들어오는 어댑터가 규칙(1~100)으로 검사한 값이다. after 가 null 이면 첫 쪽이다 */
data class ListDeliveriesQuery(
    val scope: DeliveryScope,
    val limit: Int,
    val after: DeliveryCursor?,
) {
    init {
        require(limit in 1..MAX_LIMIT) { "limit 범위 밖이다: $limit" }
    }

    private companion object {
        const val MAX_LIMIT = 100
    }
}

/** 한 쪽. next 가 null 이면 마지막 쪽이다 */
data class DeliveryPageResult(
    val items: List<DeliveryRecord>,
    val next: DeliveryCursor?,
)
