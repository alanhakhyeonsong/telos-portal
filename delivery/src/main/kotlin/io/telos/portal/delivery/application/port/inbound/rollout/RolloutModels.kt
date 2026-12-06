package io.telos.portal.delivery.application.port.inbound.rollout

import io.telos.portal.delivery.domain.model.DeliveryKey
import io.telos.portal.delivery.domain.model.DeliveryScope
import io.telos.portal.delivery.domain.model.RolloutAction
import io.telos.portal.delivery.domain.model.RolloutPhase
import io.telos.portal.delivery.domain.model.RolloutView
import io.telos.portal.delivery.domain.model.StrategySwitch

/** 한 환경의 점진 배포 조회 결과. strategySwitch 는 점진 → 롤링 전환 중일 때만 있다 */
data class RolloutResult(
    val view: RolloutView,
    val strategySwitch: StrategySwitch?,
)

/** Rollout 동작 명령. requestedBy·requestId 는 감사 로그에 남는다 */
data class RolloutActionCommand(
    val scope: DeliveryScope,
    val action: RolloutAction,
    val requestedBy: String,
    val requestId: String,
)

data class RolloutActionResult(
    val action: RolloutAction,
    val phaseBefore: RolloutPhase?,
    /** 실행 직후 다시 읽은 phase. 다시 읽지 못했으면 null (Rollouts 가 아직 반영하지 않았을 수 있다) */
    val phaseAfter: RolloutPhase?,
    /** 중단 뒤에는 Git 도 되돌리도록 롤백을 제안한다 (PD-D8, 자동 revert 하지 않는다) */
    val rollbackSuggested: Boolean,
    /** 제안하는 롤백 대상 기록의 키(커밋·빌드 번호). 없으면 null */
    val rollbackTarget: DeliveryKey?,
)
