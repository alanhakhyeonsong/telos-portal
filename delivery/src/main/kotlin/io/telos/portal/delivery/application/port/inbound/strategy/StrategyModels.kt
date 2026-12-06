package io.telos.portal.delivery.application.port.inbound.strategy

import io.telos.portal.delivery.domain.model.AppName
import io.telos.portal.delivery.domain.model.CanaryPreset
import io.telos.portal.delivery.domain.model.CommitSha
import io.telos.portal.delivery.domain.model.DeliveryStrategy
import io.telos.portal.delivery.domain.model.QuotaWarning
import io.telos.portal.delivery.domain.model.TenantId

/** 배포 전략 변경 명령. preset·manualGate 는 점진 전략에서만 쓴다. requestedBy·requestId 는 커밋 메시지·PR 본문에 남는다 */
data class ChangeStrategyCommand(
    val tenant: TenantId,
    val app: AppName,
    val strategy: DeliveryStrategy,
    val preset: CanaryPreset,
    val manualGate: Boolean,
    val requestedBy: String,
    val requestId: String,
)

enum class StrategyChangeMode {
    /** 기본 브랜치에 바로 커밋 (자동 배포 환경만 있는 앱) */
    COMMIT,

    /** PR (그 밖의 환경이 있는 앱) */
    PULL_REQUEST,

    /** 이미 같은 값이라 쓰지 않았다 */
    UNCHANGED,
}

data class StrategyChangeResult(
    val strategy: DeliveryStrategy,
    /** 점진 → 롤링 두 단계 중 1단계(detach)를 썼다. 2단계는 주기 조회가 이어 간다 */
    val twoStep: Boolean,
    val mode: StrategyChangeMode,
    val gitopsCommit: CommitSha?,
    val pullRequestUrl: String?,
    /** 블루그린 쿼터 경고(부족·확인 못함), 롤링 전환 전 정리 확인 못함 경고. 진행은 막지 않는다 (PD-D7) */
    val warnings: List<QuotaWarning> = emptyList(),
)

data class StrategySwitchReport(
    val advanced: Int,
    val stalled: Int,
)
