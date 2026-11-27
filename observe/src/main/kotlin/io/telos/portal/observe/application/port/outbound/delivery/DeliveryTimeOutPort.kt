package io.telos.portal.observe.application.port.outbound.delivery

import io.telos.portal.observe.domain.model.CommitSha
import io.telos.portal.observe.domain.model.ObserveScope
import java.time.Instant

/** 배포 기록 하나의 배포 시각 (배포 기록 원본은 delivery 모듈, 같은 포털 DB delivery_record.deployed_at) */
interface DeliveryTimeOutPort {
    /** 기록이 없으면 null, 있으면 배포 시각(없으면 deployedAt null) */
    fun find(
        scope: ObserveScope,
        commit: CommitSha,
    ): DeliveryTime?
}

data class DeliveryTime(
    val deployedAt: Instant?,
)
