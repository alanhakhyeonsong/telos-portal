package io.telos.portal.delivery.application.port.outbound.rollout

/**
 * Rollout 액션 실행 (gitops-cd 역할, 포털 액션 계정 telos-portal-cd-action, PD-D9). 포털이 GitOps 밖에서 쓰는 유일한 경로이고
 * 트래픽만 옮긴다(resume, promote-full, abort). 원하는 상태(이미지)는 Git 이다 (ADR 0035, CLAUDE.md §1)
 */
interface RolloutActionOutPort {
    /** 액션 계정 자격 증명이 설정돼 있으면 true. 없으면 액션 API 만 503 이다 */
    fun available(): Boolean

    /**
     * 도구 액션(resume, promote-full, abort)을 실행한다. 실행했으면 true, Rollout 이 없거나 액션 권한 밖이면 false.
     * 계정이 없으면 IllegalStateException(부르기 전에 available 로 본다), 그 밖의 도구 실패는 ToolApiException
     */
    fun run(
        target: RolloutTarget,
        toolAction: String,
    ): Boolean
}
