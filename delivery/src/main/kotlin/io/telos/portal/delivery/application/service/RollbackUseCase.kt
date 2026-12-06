package io.telos.portal.delivery.application.service

import io.telos.portal.common.http.ToolApiException
import io.telos.portal.delivery.DeliveryPollEnabled
import io.telos.portal.delivery.application.port.inbound.rollback.RollbackCommand
import io.telos.portal.delivery.application.port.inbound.rollback.RollbackInPort
import io.telos.portal.delivery.application.port.inbound.rollback.RollbackMode
import io.telos.portal.delivery.application.port.inbound.rollback.RollbackResult
import io.telos.portal.delivery.application.port.outbound.cd.SyncStateOutPort
import io.telos.portal.delivery.application.port.outbound.record.DeliveryRecordOutPort
import io.telos.portal.delivery.application.port.outbound.scm.GitOpsRepositoryOutPort
import io.telos.portal.delivery.application.service.support.CommitText
import io.telos.portal.delivery.application.service.support.DeployEnvPolicy
import io.telos.portal.delivery.application.service.support.RollbackPlanner
import io.telos.portal.delivery.application.service.support.ToolCalls.GITOPS_CD
import io.telos.portal.delivery.application.service.support.ToolCalls.SOURCE_CONTROL
import io.telos.portal.delivery.application.service.support.ToolFailures
import io.telos.portal.delivery.domain.exception.AppNotFoundException
import io.telos.portal.delivery.domain.exception.NoRollbackTargetException
import io.telos.portal.delivery.domain.exception.RollbackConflictException
import io.telos.portal.delivery.domain.exception.ToolApiFailedException
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service

/**
 * 롤백 (design.md §3.11.3). 대상 배포가 처음 GitOps 에 반영된 리비전의 values-image.yaml 을 그대로 되살린다
 * (digest 와 trace.sourceSha 가 함께 맞는다, design.md §4.4.1). 되살린 파일의 trace 가 대상 커밋이 아니면 거부한다.
 * 결과(동기화)는 주기 조회가 배포 기록에 반영한다
 */
@Service
@DeliveryPollEnabled
class RollbackUseCase(
    private val syncStates: SyncStateOutPort,
    private val records: DeliveryRecordOutPort,
    private val gitops: GitOpsRepositoryOutPort,
    private val planner: RollbackPlanner,
    private val deployEnvPolicy: DeployEnvPolicy,
) : RollbackInPort {
    override fun rollback(command: RollbackCommand): RollbackResult {
        val scope = command.scope
        val app = tool(GITOPS_CD) { syncStates.application(scope) } ?: throw AppNotFoundException()
        val target = planner.target(records.list(scope, WINDOW, null), command.target, command.targetBuildNumber)
        val sha = target.key.commitSha
        val content =
            tool(SOURCE_CONTROL) { gitops.imageFile(app.repository, scope, target.gitops!!.revision) }
                ?.takeIf { it.contains(sha.value) }
                ?: throw NoRollbackTargetException("이전 배포의 이미지 값 파일을 찾을 수 없습니다")
        val who = CommitText.safeName(command.requestedBy)
        val title = "rollback(${scope.app}): ${scope.environment} ${sha.value.take(SHORT)}"
        val body = "요청 ${command.requestId}, 사용자 $who. 이전 배포(소스 ${sha.value})의 이미지 값으로 되돌린다 (Telos 포털)"
        val result =
            if (deployEnvPolicy.deployEnv(app)) {
                val commit = tool(SOURCE_CONTROL) { gitops.commitImageFile(app.repository, scope, content, "$title\n\n$body") }
                RollbackResult(sha, target.key.buildNumber, RollbackMode.COMMIT, commit, null)
            } else {
                val branch = "telos/rollback/${scope.environment}/${scope.app}-${sha.value.take(SHORT)}-${command.requestId.take(SHORT)}"
                val url = tool(SOURCE_CONTROL) { gitops.proposeImageFile(app.repository, scope, branch, content, title, body) }
                RollbackResult(sha, target.key.buildNumber, RollbackMode.PULL_REQUEST, null, url)
            }
        log.info(
            "롤백 요청 scope={} target={} build={} mode={} requestId={}",
            scope,
            sha,
            target.key.buildNumber,
            result.mode,
            command.requestId,
        )
        return result
    }

    /** 409·422 는 GitOps 저장소 쓰기의 충돌(그사이 값 파일·브랜치가 바뀜)이다. 다른 도구의 같은 상태는 충돌이 아니라 호출 실패다 */
    private fun <T> tool(
        role: String,
        call: () -> T,
    ): T =
        try {
            call()
        } catch (e: ToolApiException) {
            log.warn("롤백 도구 호출 실패 role={} summary={}", role, ToolFailures.summary(e))
            if (role == SOURCE_CONTROL && (e.status == CONFLICT || e.status == UNPROCESSABLE)) throw RollbackConflictException()
            throw ToolApiFailedException(role, e.status, e)
        }

    private companion object {
        val log = LoggerFactory.getLogger(RollbackUseCase::class.java)
        const val WINDOW = 50
        const val SHORT = 7
        const val CONFLICT = 409
        const val UNPROCESSABLE = 422
    }
}
