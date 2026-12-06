package io.telos.portal.delivery.application.port.inbound.history

import io.telos.portal.delivery.domain.model.DeliveryKey
import io.telos.portal.delivery.domain.model.DeliveryRecord

/** 배포 기록 조회 (앱 상세 > 배포 추적, design.md §3.13.5). 인가는 부르는 쪽(들어오는 어댑터)이 먼저 한다 */
interface DeliveryHistoryInPort {
    /** 한 범위(팀·앱·환경)의 기록을 최근 것부터(처음 본 시각 내림차순, 같으면 id 내림차순) 준다. 없으면 빈 목록 */
    fun list(query: ListDeliveriesQuery): DeliveryPageResult

    /** 기록 하나. key.buildNumber 가 null 이면 그 커밋의 가장 새 빌드 기록이다. 없으면 DeliveryNotFoundException */
    fun get(key: DeliveryKey): DeliveryRecord
}
