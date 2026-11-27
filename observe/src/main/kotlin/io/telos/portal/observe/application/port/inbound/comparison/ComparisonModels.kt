package io.telos.portal.observe.application.port.inbound.comparison

import io.telos.portal.observe.domain.model.Alert
import io.telos.portal.observe.domain.model.CommitSha
import io.telos.portal.observe.domain.model.ObserveScope
import java.time.Duration
import java.time.Instant

data class ComparisonQuery(
    val scope: ObserveScope,
    val commit: CommitSha,
    /** 10·30·60분 중 하나 (들어오는 어댑터가 검사) */
    val window: Duration,
)

/** 신호 하나의 전·후 값. 값이 없으면(앱 지표 없음, 아직 시간이 안 됨) null */
data class SignalChange(
    val id: String,
    val unit: String,
    val before: Double?,
    val after: Double?,
)

data class ComparisonResult(
    val deployedAt: Instant,
    val window: Duration,
    /** 배포 뒤 구간이 아직 다 지나지 않았으면 지금까지만 본다 */
    val afterComplete: Boolean,
    val signals: List<SignalChange>,
    /** 전·후 구간에 울린 앱 알림 */
    val alerts: List<Alert>,
)
