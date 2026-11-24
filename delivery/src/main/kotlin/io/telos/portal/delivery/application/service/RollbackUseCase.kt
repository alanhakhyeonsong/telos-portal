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
import io.telos.portal.delivery.application.service.support.PollSettings
import io.telos.portal.delivery.application.service.support.RollbackPlanner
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
    private val settings: PollSettings,
) : RollbackInPort {
    override fun rollback(command: RollbackCommand): RollbackResult {
        val scope = command.scope
        val app = tool { syncStates.application(scope) } ?: throw AppNotFoundException()
        val target = planner.target(records.list(scope, WINDOW, null), command.target)
        val sha = target.key.commitSha
        val content =
            tool { gitops.imageFile(app.repository, scope, target.gitops!!.revision) }
                ?.takeIf { it.contains(sha.value) }
                ?: throw NoRollbackTargetException("이전 배포의 이미지 값 파일을 찾을 수 없습니다")
        val who = SAFE_NAME.replace(command.requestedBy, "_").take(MAX_NAME)
        val title = "rollback(${scope.app}): ${scope.environment} ${sha.value.take(SHORT)}"
        val body = "요청 ${command.requestId}, 사용자 $who. 이전 배포(소스 ${sha.value})의 이미지 값으로 되돌린다 (Telos 포털)"
        val result =
            if (scope.environment == settings.ciEnvironment) {
                val commit = tool { gitops.commitImageFile(app.repository, scope, content, "$title\n\n$body") }
                RollbackResult(sha, RollbackMode.COMMIT, commit, null)
            } else {
                val branch = "telos/rollback/${scope.environment}/${scope.app}-${sha.value.take(SHORT)}-${command.requestId.take(SHORT)}"
                val url = tool { gitops.proposeImageFile(app.repository, scope, branch, content, title, body) }
                RollbackResult(sha, RollbackMode.PULL_REQUEST, null, url)
            }
        log.info("롤백 요청 scope={} target={} mode={} requestId={}", scope, sha, result.mode, command.requestId)
        return result
    }

    private fun <T> tool(call: () -> T): T =
        try {
            call()
        } catch (e: ToolApiException) {
            log.warn("GitOps 저장소 호출 실패 summary={}", ToolFailures.summary(e))
            if (e.status == CONFLICT || e.status == UNPROCESSABLE) throw RollbackConflictException()
            throw ToolApiFailedException(ROLE, e.status)
        }

    private companion object {
        val log = LoggerFactory.getLogger(RollbackUseCase::class.java)
        const val WINDOW = 50
        const val SHORT = 7
        const val MAX_NAME = 64
        const val CONFLICT = 409
        const val UNPROCESSABLE = 422
        const val ROLE = "source-control"

        /** 커밋 메시지에 넣는 사용자 이름은 허용 문자만 (줄바꿈·제어 문자 주입 방지) */
        val SAFE_NAME = Regex("[^A-Za-z0-9._@-]")
    }
}
