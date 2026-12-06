package io.telos.portal.delivery.domain.model

import io.telos.portal.delivery.domain.exception.RolloutRequestInvalidException
import io.telos.portal.delivery.domain.exception.RolloutStateConflictException
import java.time.Duration
import java.time.Instant

/**
 * 배포 전략 (design.md §4.5, ADR 0035). 표준 앱 차트 workload.strategy 값과 맞춘다(telos-app 0.5.0).
 * BLUE_GREEN·CANARY 는 Deployment 대신 Argo Rollouts Rollout 을 만든다. Recreate 는 포털이 고르지 않는다
 */
enum class DeliveryStrategy(
    val chartValue: String,
) {
    ROLLING("RollingUpdate"),
    BLUE_GREEN("BlueGreen"),
    CANARY("Canary"),
    ;

    val progressive: Boolean get() = this != ROLLING

    companion object {
        /** 차트 값으로. 모르는 값(Recreate 포함)이면 null */
        fun ofChartValue(value: String?): DeliveryStrategy? = entries.firstOrNull { it.chartValue == value }

        /** API 값(UPPER_SNAKE_CASE). 그 밖은 RolloutRequestInvalidException */
        fun parse(value: String): DeliveryStrategy =
            entries.firstOrNull { it.name == value }
                ?: throw RolloutRequestInvalidException("strategy 는 ${entries.joinToString { it.name }} 중 하나입니다")
    }
}

/** 카나리 단계 프리셋 (차트 workload.progressive.preset). standard: 20% → 정지 → 50% → 정지 → 100%, fast: 50% → 정지 → 100% */
enum class CanaryPreset(
    val chartValue: String,
) {
    STANDARD("standard"),
    FAST("fast"),
    ;

    companion object {
        /** API 값. 비우면 STANDARD. 그 밖은 RolloutRequestInvalidException */
        fun parse(value: String?): CanaryPreset =
            if (value == null) {
                STANDARD
            } else {
                entries.firstOrNull { it.name == value }
                    ?: throw RolloutRequestInvalidException("preset 은 ${entries.joinToString { it.name }} 중 하나입니다")
            }
    }
}

/** Rollout status.phase (Argo Rollouts). 모르는 값은 UNKNOWN */
enum class RolloutPhase {
    HEALTHY,
    PROGRESSING,
    PAUSED,
    DEGRADED,
    UNKNOWN,
    ;

    companion object {
        fun of(value: String?): RolloutPhase = entries.firstOrNull { it.name.equals(value, ignoreCase = true) } ?: UNKNOWN
    }
}

/** 포털이 Rollout 에 하는 동작과 Argo CD 내장 Rollout 액션 (계획서 핵심 로직 3) */
enum class RolloutAction(
    val toolAction: String,
) {
    /** 카나리 다음 단계 (resume) */
    ADVANCE("resume"),

    /** 끝까지 진행·블루그린 전환 (promote-full) */
    PROMOTE_FULL("promote-full"),

    /** 중단. 트래픽을 안정 버전으로 돌린다. Git 은 그대로라 롤백을 이어서 제안한다 (PD-D8) */
    ABORT("abort"),
    ;

    companion object {
        /** API 값. 그 밖은 RolloutRequestInvalidException */
        fun parse(value: String): RolloutAction =
            entries.firstOrNull { it.name == value }
                ?: throw RolloutRequestInvalidException("action 은 ${entries.joinToString { it.name }} 중 하나입니다")
    }
}

/**
 * 한 환경의 점진 배포 상태 (계획서 핵심 로직 2). Rollout 이 없으면 ROLLING 하나로 끝난다(rolling()).
 * 카나리 비율은 Rollout status 값(canaryWeight)과 HTTPRoute canary backendRef weight(routeCanaryWeight)를 함께 둔다.
 * 정지한 지, 또는 진행 중(PROGRESSING) 상태가 마지막으로 바뀐 지 MISMATCH_SETTLE(30초)이 지났는데도 둘이 다르면 trafficMismatch 다
 * (ADR 0035 실측 함정 1·2 가 다시 나면 화면에 경고가 뜬다. 컨트롤러가 라우트를 못 바꿔 진행 중에 멈춘 경우도 잡는다, 리뷰 2026-12-06).
 * 기준 시각(pausedSince, progressingSince)은 클러스터 시각이고 observedAt 은 포털 시계라 시계 차이만큼 30초가 늘거나 준다.
 * 액션 직후에는 컨트롤러가 라우트와 status 를 차례로 바꾸고 Argo CD 캐시도 늦어 잠깐 다를 수 있어 바로 판정하지 않는다(계획 FX-D2, I3).
 * 카나리 라우트에 canary backendRef 가 아예 없으면 routeNotReady 다(전략 커밋 뒤 동기화가 HTTPRoute 를 건너뛰어 Rollout 이 비율을 못 바꾸고 멈춘 경우)
 */
data class RolloutView(
    val strategy: DeliveryStrategy,
    /** 점진 → 롤링 전환 1단계(detach)의 Rollout. Service·라우트를 놓은 상태다 */
    val detached: Boolean,
    /** Rollout 이 없으면 null */
    val phase: RolloutPhase?,
    val aborted: Boolean,
    /** 카나리 현재 단계(0부터). 카나리가 아니면 null */
    val currentStep: Int?,
    val totalSteps: Int?,
    /** Rollout status.canary.weights.canary.weight */
    val canaryWeight: Int?,
    /** HTTPRoute 의 canary backendRef weight. 라우트가 없으면 null */
    val routeCanaryWeight: Int?,
    /** 블루그린 active·preview Pod 템플릿 해시 */
    val activeRevision: String?,
    val previewRevision: String?,
    /** 블루그린 미리보기 주소 (미리보기 HTTPRoute 의 첫 호스트) */
    val previewUrl: String?,
    /** 안정 ReplicaSet 이미지(digest 포함) */
    val stableImage: String?,
    /** 진행 중인 새 버전 이미지. 진행 중이 아니면 null */
    val canaryImage: String?,
    val pausedSince: Instant?,
    /**
     * 카나리 트래픽 라우팅 HTTPRoute(live)에 canary Service backendRef 가 있으면 true, 없으면 false.
     * 카나리가 아니거나 라우팅 설정·라우트를 읽지 못했으면 null
     */
    val routeCanaryBackend: Boolean? = null,
    /** 이 상태를 읽은 시각. 모르면 null 이고 trafficMismatch 를 판정하지 않는다 */
    val observedAt: Instant? = null,
    /** 카나리 비율 단계(setWeight 기준). 카나리가 아니거나 steps 가 없으면 null */
    val weightProgress: CanaryWeightProgress? = null,
    /** Rollout status.conditions 의 Progressing lastUpdateTime (진행 상태가 마지막으로 바뀐 시각). 모르면 null */
    val progressingSince: Instant? = null,
    /** Rollout status.stableRS (안정 ReplicaSet 의 Pod 템플릿 해시, ReplicaSet 이름은 <rollout>-<해시>). 모르면 null */
    val stableRevision: String? = null,
) {
    val trafficMismatch: Boolean
        get() {
            if (strategy != DeliveryStrategy.CANARY || canaryWeight == null || routeCanaryWeight == null) return false
            if (canaryWeight == routeCanaryWeight || observedAt == null) return false
            val since =
                when (phase) {
                    RolloutPhase.PAUSED -> pausedSince
                    RolloutPhase.PROGRESSING -> progressingSince
                    else -> null
                } ?: return false
            return Duration.between(since, observedAt) >= MISMATCH_SETTLE
        }

    /**
     * 라우트 미반영으로 멈춤 (2026-11-30 nhncloud alpha 실측). 롤링 → 카나리 커밋 뒤 Argo CD 가 오래된 diff 로 Rollout·canary Service 만 적용하고
     * HTTPRoute 를 건너뛰면 Rollout 은 TrafficRoutingError(backendRef was not found in httpRoute)로 Healthy 가 되지 못하고 동기화 작업이 끝나지 않는다.
     * 사람이 동기화를 끝내고 다시 시작해야 풀린다
     */
    val routeNotReady: Boolean
        get() = strategy == DeliveryStrategy.CANARY && !detached && routeCanaryBackend == false

    /** 진행 중(정지 포함). 이때 전략을 바꾸면 Rollout 이 지워지거나 다시 만들어진다 */
    val inProgress: Boolean get() = phase == RolloutPhase.PAUSED || phase == RolloutPhase.PROGRESSING

    /**
     * 지금 상태에서 그 동작에 쓸 도구 액션. 할 수 없으면 RolloutStateConflictException (계획서 핵심 로직 3-3).
     * ADVANCE 는 카나리 Paused, PROMOTE_FULL 은 카나리 Paused·Progressing 또는 블루그린 Paused, ABORT 는 Paused·Progressing
     */
    fun toolActionFor(action: RolloutAction): String {
        val allowed =
            !detached &&
                when (action) {
                    RolloutAction.ADVANCE -> strategy == DeliveryStrategy.CANARY && phase == RolloutPhase.PAUSED
                    RolloutAction.PROMOTE_FULL ->
                        (strategy == DeliveryStrategy.CANARY && inProgress) ||
                            (strategy == DeliveryStrategy.BLUE_GREEN && phase == RolloutPhase.PAUSED)
                    RolloutAction.ABORT -> strategy.progressive && inProgress
                }
        if (!allowed) throw RolloutStateConflictException(action, strategy, phase)
        return action.toolAction
    }

    companion object {
        /** 정지 뒤 비율 불일치를 판정하기까지 기다리는 시간 (FX-D2) */
        val MISMATCH_SETTLE: Duration = Duration.ofSeconds(30)

        /** Rollout 이 없는 환경 (Deployment 롤링) */
        fun rolling() =
            RolloutView(DeliveryStrategy.ROLLING, false, null, false, null, null, null, null, null, null, null, null, null, null)
    }
}

/**
 * 카나리 비율 단계 (계획 portal-progressive-delivery-fixes L4, FX-D3). Rollout steps 는 정지(pause)를 포함해 세서
 * currentStepIndex/steps 개수로 보이면 50% 정지가 "4/4" 처럼 마지막 단계로 보인다(I5). 사용자가 보는 것은 비율이라 setWeight 만 센다.
 * - weightSteps: setWeight 값을 차례로, 마지막이 100 이 아니면 100(암묵 완료)을 더한다. 표준 프리셋 [20, 50, 100], 빠르게 [50, 100]
 * - currentWeightStep: 지난 비율 단계 수(0..weightSteps 개수). currentStepIndex 앞의 setWeight 개수이고, 모든 steps 를 지나면 전부다
 */
data class CanaryWeightProgress(
    val weightSteps: List<Int>,
    val currentWeightStep: Int,
) {
    companion object {
        private const val FULL = 100

        /**
         * steps 는 Rollout spec.strategy.canary.steps 를 차례로 옮긴 것이다: setWeight 단계는 그 비율, 그 밖(pause 등)은 null.
         * steps 가 비면(서비스 없는 detach Rollout 등) null. currentStepIndex 가 없으면 시작 전(0)으로 본다
         */
        fun of(
            steps: List<Int?>,
            currentStepIndex: Int?,
        ): CanaryWeightProgress? {
            if (steps.isEmpty()) return null
            val weights = steps.filterNotNull().let { if (it.lastOrNull() == FULL) it else it + FULL }
            val index = (currentStepIndex ?: 0).coerceIn(0, steps.size)
            val passed = if (index == steps.size) weights.size else steps.take(index).count { it != null }
            return CanaryWeightProgress(weights, passed)
        }
    }
}

/** 점진 → 롤링 전환 진행 (계획서 핵심 로직 1-5). 상태의 원본은 Git 의 values-strategy.yaml(detach: true)이다 */
enum class StrategySwitchStage {
    /** 1단계(detach)를 썼고 2단계(RollingUpdate)를 기다린다 */
    SWITCHING_TO_ROLLING,

    /** 1단계를 쓴 지 10분이 넘었는데 2단계로 가지 못했다 (동기화·Service 해시 정리가 멈춤) */
    STRATEGY_SWITCH_STALLED,
}

data class StrategySwitch(
    val stage: StrategySwitchStage,
    /** 1단계를 쓴 시각(파일 주석). 알 수 없으면 null 이고 그때는 멈춤으로 보지 않는다 */
    val requestedAt: Instant?,
) {
    companion object {
        /** 1단계에서 2단계까지 기다리는 상한 (계획서 핵심 로직 1-5) */
        val STALL_AFTER: Duration = Duration.ofMinutes(10)

        fun of(
            requestedAt: Instant?,
            now: Instant,
        ): StrategySwitch {
            val stalled = requestedAt != null && Duration.between(requestedAt, now) > STALL_AFTER
            return StrategySwitch(
                if (stalled) StrategySwitchStage.STRATEGY_SWITCH_STALLED else StrategySwitchStage.SWITCHING_TO_ROLLING,
                requestedAt,
            )
        }
    }
}
