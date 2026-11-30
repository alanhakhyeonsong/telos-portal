package io.telos.portal.delivery.application.port.inbound.rollout

import io.telos.portal.delivery.domain.model.DeliveryRecord
import io.telos.portal.delivery.domain.model.DeliveryScope
import io.telos.portal.delivery.domain.model.RolloutView

/** 점진 배포 상태 조회 (계획서 핵심 로직 2, design.md §4.5). 인가는 부르는 쪽이 먼저 한다(deploy:Read) */
interface GetRolloutInPort {
    /**
     * 범위의 Rollout 상태와 전략 전환 진행. Rollout 이 없으면 전략 ROLLING.
     * Application 이 없으면 AppNotFoundException(404), 도구 호출 실패는 ToolApiFailedException(502)
     */
    fun rollout(scope: DeliveryScope): RolloutResult

    /**
     * 배포 기록 상세에 붙일 상태. 그 기록이 범위의 최신 기록이고 진행 중(GITOPS_APPLIED)일 때만 주고, 그 밖이나 조회 실패면 null 이다
     * (상세는 기록이 본체라 부가 패널 때문에 실패하지 않는다, PD-D6)
     */
    fun forDelivery(record: DeliveryRecord): RolloutView?
}
