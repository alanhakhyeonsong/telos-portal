package io.telos.portal.delivery.application.port.inbound.rollout

/**
 * Rollout 진행·전환·중단 (계획서 핵심 로직 3, ADR 0035). 포털 액션 계정으로 Argo CD resource action 을 부른다.
 * 인가는 부르는 쪽이 먼저 한다(ADVANCE·PROMOTE_FULL 은 deploy:Advance, ABORT 는 deploy:Abort)
 */
interface RolloutActionInPort {
    /**
     * 액션 계정이 없으면 ToolsDisabledException(503), Application 이 없으면 AppNotFoundException(404),
     * 지금 상태에서 할 수 없으면 RolloutStateConflictException(409), 도구 호출 실패는 ToolApiFailedException(502)
     */
    fun act(command: RolloutActionCommand): RolloutActionResult
}
