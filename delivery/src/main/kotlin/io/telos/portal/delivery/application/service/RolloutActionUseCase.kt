package io.telos.portal.delivery.application.service

import io.telos.portal.common.http.ToolApiException
import io.telos.portal.delivery.DeliveryPollEnabled
import io.telos.portal.delivery.application.port.inbound.rollout.RolloutActionCommand
import io.telos.portal.delivery.application.port.inbound.rollout.RolloutActionInPort
import io.telos.portal.delivery.application.port.inbound.rollout.RolloutActionResult
import io.telos.portal.delivery.application.port.outbound.record.DeliveryRecordOutPort
import io.telos.portal.delivery.application.port.outbound.rollout.RolloutActionOutPort
import io.telos.portal.delivery.application.port.outbound.rollout.RolloutStateOutPort
import io.telos.portal.delivery.application.service.support.RollbackPlanner
import io.telos.portal.delivery.application.service.support.ToolCalls
import io.telos.portal.delivery.application.service.support.ToolCalls.GITOPS_CD
import io.telos.portal.delivery.application.service.support.ToolFailures
import io.telos.portal.delivery.domain.exception.AppNotFoundException
import io.telos.portal.delivery.domain.exception.NoRollbackTargetException
import io.telos.portal.delivery.domain.exception.RolloutStateConflictException
import io.telos.portal.delivery.domain.exception.ToolsDisabledException
import io.telos.portal.delivery.domain.model.DeliveryKey
import io.telos.portal.delivery.domain.model.DeliveryScope
import io.telos.portal.delivery.domain.model.RolloutAction
import io.telos.portal.delivery.domain.model.RolloutPhase
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service

/**
 * Rollout 진행·전환·중단 (계획서 핵심 로직 3, ADR 0035). 상태를 조회 계정으로 다시 읽어 그 동작이 맞는지 보고(RolloutView.toolActionFor),
 * 리소스 위치는 조회 결과에서만 얻어 액션 계정으로 Argo CD resource action 을 부른다. 트래픽만 옮기고 Git 은 바꾸지 않는다.
 * 감사: 인가 판정은 AccessGuard 가 감사 기록에 남기고(롤백과 같다), 실행 결과(동작, 전·후 phase)는 여기서 구조 로그로 남긴다.
 * 중단 뒤에는 롤백을 제안만 한다(PD-D8, 자동 revert 하지 않는다). 대상은 RollbackPlanner 와 같은 규칙이다
 */
@Service
@DeliveryPollEnabled
class RolloutActionUseCase(
    private val rollouts: RolloutStateOutPort,
    private val actions: RolloutActionOutPort,
    private val records: DeliveryRecordOutPort,
    private val planner: RollbackPlanner,
) : RolloutActionInPort {
    override fun act(command: RolloutActionCommand): RolloutActionResult {
        if (!actions.available()) throw ToolsDisabledException()
        val scope = command.scope
        val before = ToolCalls.call(GITOPS_CD) { rollouts.rollout(scope) } ?: throw AppNotFoundException()
        val toolAction = before.view.toolActionFor(command.action)
        // toolActionFor 가 Rollout 없음(ROLLING)을 이미 거른다
        val target = before.target ?: throw RolloutStateConflictException(command.action, before.view.strategy, before.view.phase)
        val done = ToolCalls.call(GITOPS_CD) { actions.run(target, toolAction) }
        if (!done) {
            // 그사이 Rollout 이 사라졌거나(전략 변경) 액션 계정 권한이 테넌트 프로젝트에 없다. 둘 다 사용자가 새로 고친 뒤 다시 볼 일이다
            log.warn(
                "Rollout 액션 거부 scope={} action={} application={} requestId={}",
                scope,
                toolAction,
                target.application,
                command.requestId,
            )
            throw RolloutStateConflictException(command.action, before.view.strategy, before.view.phase)
        }
        val after = phaseAfter(scope)
        val suggestion = if (command.action == RolloutAction.ABORT) rollbackTarget(scope) else null
        log.info(
            "Rollout 액션 실행 scope={} action={} before={} after={} requestedBy={} requestId={} rollbackTarget={}",
            scope,
            command.action,
            before.view.phase,
            after,
            command.requestedBy,
            command.requestId,
            suggestion,
        )
        return RolloutActionResult(command.action, before.view.phase, after, command.action == RolloutAction.ABORT, suggestion)
    }

    /** 실행은 이미 끝났다. 다시 읽기 실패로 응답을 실패시키지 않는다(Rollouts 가 아직 반영하지 않았을 수도 있다) */
    private fun phaseAfter(scope: DeliveryScope): RolloutPhase? =
        try {
            rollouts.rollout(scope)?.view?.phase
        } catch (e: ToolApiException) {
            log.warn("Rollout 액션 뒤 상태 조회 실패 scope={} summary={}", scope, ToolFailures.summary(e))
            null
        }

    /** 중단 뒤 Git 을 맞출 롤백 대상 (RollbackPlanner: 중단으로 DEGRADED·재동기화 대기가 된 기록 앞의 지금 배포). 없으면 null */
    private fun rollbackTarget(scope: DeliveryScope): DeliveryKey? =
        try {
            planner.target(records.list(scope, WINDOW, null), null).key
        } catch (_: NoRollbackTargetException) {
            null
        }

    private companion object {
        val log = LoggerFactory.getLogger(RolloutActionUseCase::class.java)

        /** RollbackUseCase 와 같은 창 */
        const val WINDOW = 50
    }
}
