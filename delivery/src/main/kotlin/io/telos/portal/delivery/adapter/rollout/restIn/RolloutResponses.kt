package io.telos.portal.delivery.adapter.rollout.restIn

import io.telos.portal.delivery.application.port.inbound.rollout.RolloutActionResult
import io.telos.portal.delivery.domain.model.RolloutView
import io.telos.portal.delivery.domain.model.StrategySwitch
import java.time.Instant

/**
 * 한 환경의 점진 배포 상태 (ADR 0035, design.md §4.5). Rollout 이 없으면 strategy ROLLING 이고 나머지는 null·false 다.
 * 배포 기록 상세에도 같은 모양으로 붙는다(그때 strategySwitch 는 null)
 */
data class RolloutResponse(
    /** ROLLING, BLUE_GREEN, CANARY */
    val strategy: String,
    /** 점진 → 롤링 전환 1단계(Service·라우트를 놓은 Rollout) */
    val detached: Boolean,
    /** HEALTHY, PROGRESSING, PAUSED, DEGRADED, UNKNOWN. Rollout 이 없으면 null */
    val phase: String?,
    val aborted: Boolean,
    /** 카나리 현재 단계(0부터)와 전체 단계 수. 정지(pause)도 단계로 센 Rollout 원값이다. 화면 표기는 weightSteps 를 쓴다 */
    val currentStep: Int?,
    val totalSteps: Int?,
    /** 카나리 비율 단계(%), 마지막 100 포함. 표준 [20, 50, 100]. 카나리가 아니거나 단계가 없으면 null */
    val weightSteps: List<Int>?,
    /** 지난 비율 단계 수(0..weightSteps 개수). 20% 정지면 1, 끝나면 weightSteps 개수 */
    val currentWeightStep: Int?,
    /** Rollout 이 기록한 카나리 비율(%) */
    val canaryWeight: Int?,
    /** HTTPRoute 의 카나리 weight. canaryWeight 와 다르면 trafficMismatch */
    val routeCanaryWeight: Int?,
    val trafficMismatch: Boolean,
    /**
     * 카나리인데 HTTPRoute 에 canary backendRef 가 없다. Git 의 라우트 변경이 동기화에서 빠져 Rollout 이 비율을 바꾸지 못하고 멈췄다
     * (2026-11-30 실측). 동기화를 끝내고 다시 시작해야 풀린다
     */
    val routeNotReady: Boolean,
    /** 블루그린 active·preview Pod 템플릿 해시 */
    val activeRevision: String?,
    val previewRevision: String?,
    val previewUrl: String?,
    /** 이미지 참조(digest 포함) */
    val stableImage: String?,
    val canaryImage: String?,
    val pausedSince: Instant?,
    /** 점진 → 롤링 전환 중이면 진행 단계 */
    val strategySwitch: StrategySwitchResponse?,
) {
    companion object {
        fun from(
            v: RolloutView,
            switch: StrategySwitch?,
        ) = RolloutResponse(
            strategy = v.strategy.name,
            detached = v.detached,
            phase = v.phase?.name,
            aborted = v.aborted,
            currentStep = v.currentStep,
            totalSteps = v.totalSteps,
            weightSteps = v.weightProgress?.weightSteps,
            currentWeightStep = v.weightProgress?.currentWeightStep,
            canaryWeight = v.canaryWeight,
            routeCanaryWeight = v.routeCanaryWeight,
            trafficMismatch = v.trafficMismatch,
            routeNotReady = v.routeNotReady,
            activeRevision = v.activeRevision,
            previewRevision = v.previewRevision,
            previewUrl = v.previewUrl,
            stableImage = v.stableImage,
            canaryImage = v.canaryImage,
            pausedSince = v.pausedSince,
            strategySwitch = switch?.let { StrategySwitchResponse(it.stage.name, it.requestedAt) },
        )
    }
}

data class StrategySwitchResponse(
    /** SWITCHING_TO_ROLLING(1단계 뒤 2단계 대기), STRATEGY_SWITCH_STALLED(10분 넘게 진행 없음) */
    val stage: String,
    /** 1단계를 쓴 시각. 알 수 없으면 null */
    val requestedAt: Instant?,
)

/** Rollout 동작 결과. 중단이면 rollbackSuggested=true 와 롤백 대상(없으면 null)을 준다. 화면은 기존 롤백 API 로 Git 을 되돌린다 */
data class RolloutActionResponse(
    /** ADVANCE, PROMOTE_FULL, ABORT */
    val action: String,
    val phaseBefore: String?,
    /** 실행 직후 다시 읽은 상태. 아직 반영 전일 수 있고, 읽지 못했으면 null */
    val phaseAfter: String?,
    val rollbackSuggested: Boolean,
    val rollbackTargetCommitSha: String?,
    /** 롤백 대상의 빌드 번호. 같은 커밋 재빌드를 가른다(FX-D1). 빌드를 모르는 기록이면 null. 롤백 요청의 targetBuildNumber 로 넘긴다 */
    val rollbackTargetBuildNumber: Long?,
) {
    companion object {
        fun from(r: RolloutActionResult) =
            RolloutActionResponse(
                r.action.name,
                r.phaseBefore?.name,
                r.phaseAfter?.name,
                r.rollbackSuggested,
                r.rollbackTarget?.commitSha?.value,
                r.rollbackTarget?.buildNumber,
            )
    }
}
