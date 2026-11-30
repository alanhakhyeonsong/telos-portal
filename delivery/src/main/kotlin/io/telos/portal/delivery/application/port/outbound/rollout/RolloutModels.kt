package io.telos.portal.delivery.application.port.outbound.rollout

import io.telos.portal.delivery.domain.model.RolloutView

/**
 * 액션을 보낼 Rollout 의 위치. 모두 GitOps 도구 조회 결과(Application 이름, status.resources)에서 얻은 값이다.
 * 사용자 입력을 그대로 넣지 않는다 (계획서 핵심 로직 3-4)
 */
data class RolloutTarget(
    /** Argo CD Application 이름 */
    val application: String,
    val namespace: String,
    val name: String,
    /** Rollout API 버전 (예: v1alpha1) */
    val version: String,
)

/** 한 환경의 Rollout 관찰. Rollout 이 없으면 target 이 null 이고 view 는 RolloutView.rolling() 이다 */
data class ObservedRollout(
    val target: RolloutTarget?,
    val view: RolloutView,
)
