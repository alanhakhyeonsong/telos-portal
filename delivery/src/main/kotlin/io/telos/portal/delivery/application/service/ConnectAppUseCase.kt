package io.telos.portal.delivery.application.service

import io.telos.portal.common.http.ToolApiException
import io.telos.portal.delivery.DeliveryPollEnabled
import io.telos.portal.delivery.application.port.inbound.connect.ConnectAppInPort
import io.telos.portal.delivery.application.port.inbound.connect.ConnectCommand
import io.telos.portal.delivery.application.port.inbound.connect.ConnectResult
import io.telos.portal.delivery.application.port.inbound.connect.ConnectionState
import io.telos.portal.delivery.application.port.inbound.connect.ConnectionStatus
import io.telos.portal.delivery.application.port.outbound.cd.SyncStateOutPort
import io.telos.portal.delivery.application.port.outbound.cd.TenantProjectOutPort
import io.telos.portal.delivery.application.port.outbound.ci.CiBuildOutPort
import io.telos.portal.delivery.application.port.outbound.scm.AppDefinitionOutPort
import io.telos.portal.delivery.application.service.support.AppDefinitionFiles
import io.telos.portal.delivery.application.service.support.CommitText
import io.telos.portal.delivery.application.service.support.ConnectSettings
import io.telos.portal.delivery.application.service.support.ToolCalls.CI_ENGINE
import io.telos.portal.delivery.application.service.support.ToolCalls.GITOPS_CD
import io.telos.portal.delivery.application.service.support.ToolCalls.SOURCE_CONTROL
import io.telos.portal.delivery.application.service.support.ToolFailures
import io.telos.portal.delivery.domain.exception.AppAlreadyConnectedException
import io.telos.portal.delivery.domain.exception.ConnectInProgressException
import io.telos.portal.delivery.domain.exception.ConnectRequestInvalidException
import io.telos.portal.delivery.domain.exception.ConnectionNotFoundException
import io.telos.portal.delivery.domain.exception.GitOpsRepositoryMissingException
import io.telos.portal.delivery.domain.exception.ToolApiFailedException
import io.telos.portal.delivery.domain.model.AppConnectionSpec
import io.telos.portal.delivery.domain.model.AppName
import io.telos.portal.delivery.domain.model.TenantId
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service

/**
 * 저장소 연결 (5-5 P5f). 팀 GitOps 저장소와 배포할 수 있는 환경은 GitOps 도구의 테넌트 프로젝트에서 읽는다(포털은 플랫폼 카탈로그를 읽지 않는다).
 * 연결 브랜치는 앱마다 하나(telos/connect/<app>)다. 닫힌 PR 의 브랜치는 지우고 다시 만든다.
 * 상태는 저장하지 않고 PR·앱 정의·GitOps 도구 앱·CI Job 을 그때그때 읽는다
 */
@Service
@DeliveryPollEnabled
class ConnectAppUseCase(
    private val projects: TenantProjectOutPort,
    private val definitions: AppDefinitionOutPort,
    private val syncStates: SyncStateOutPort,
    private val builds: CiBuildOutPort,
    private val settings: ConnectSettings,
) : ConnectAppInPort {
    override fun connect(command: ConnectCommand): ConnectResult {
        val project = tool(GITOPS_CD) { projects.project(command.tenant) } ?: throw GitOpsRepositoryMissingException()
        val environments = command.environments.ifEmpty { project.environments.take(1) }
        val outside = environments.filterNot { it in project.environments }
        if (outside.isNotEmpty()) throw ConnectRequestInvalidException("팀이 배포할 수 없는 환경입니다: ${outside.joinToString()}")
        val spec =
            AppConnectionSpec(
                command.tenant,
                command.app,
                command.source,
                environments,
                command.workload,
                command.containerPort,
                command.autoDeploy,
            )
        val repo = project.gitopsRepository
        val branch = branch(command.app)
        if (tool(SOURCE_CONTROL) { definitions.appDefined(repo, command.app) }) throw AppAlreadyConnectedException()
        if (tool(SOURCE_CONTROL) { definitions.proposals(repo, branch) }.any { it.open }) throw ConnectInProgressException()
        if (tool(SOURCE_CONTROL) { definitions.deleteBranch(repo, branch) }) log.info("닫힌 연결 PR 의 브랜치를 지움 repo={} branch={}", repo, branch)
        val who = CommitText.safeName(command.requestedBy)
        val title = "connect(${command.app}): ${command.source}"
        val body =
            "요청 ${command.requestId}, 사용자 $who. 앱 ${command.app} 을 소스 저장소 ${command.source} 와 연결한다 (Telos 포털).\n\n" +
                "병합하면 GitOps 도구가 환경(${environments.joinToString()})별 앱을 만들고, 프로비저너 앱 대조가 CI Job 과 소스 저장소 키를 만든다. " +
                "소스 저장소에 프로비저너 GitHub App 이 설치돼 있어야 한다."
        val files = AppDefinitionFiles.of(spec, settings.chartVersion)
        val url = tool(SOURCE_CONTROL) { definitions.propose(repo, branch, files, title, body) }
        log.info("저장소 연결 PR tenant={} app={} source={} requestId={}", command.tenant, command.app, command.source, command.requestId)
        return ConnectResult(command.app, branch, url)
    }

    override fun connection(
        tenant: TenantId,
        app: AppName,
    ): ConnectionStatus {
        val repo = (tool(GITOPS_CD) { projects.project(tenant) } ?: throw ConnectionNotFoundException()).gitopsRepository
        val latest = tool(SOURCE_CONTROL) { definitions.proposals(repo, branch(app)) }.firstOrNull()
        if (!tool(SOURCE_CONTROL) { definitions.appDefined(repo, app) }) {
            val state =
                when {
                    latest == null || latest.merged -> throw ConnectionNotFoundException()
                    latest.open -> ConnectionState.PULL_REQUEST_OPEN
                    else -> ConnectionState.PULL_REQUEST_CLOSED
                }
            return ConnectionStatus(app, state, latest.url, emptyList(), false)
        }
        val environments =
            tool(GITOPS_CD) { syncStates.applications() }
                .filter { it.scope.tenant == tenant && it.scope.app == app }
                .map { it.scope.environment }
                .distinct()
        val job = tool(CI_ENGINE) { builds.jobExists(tenant, app) }
        val state = if (job) ConnectionState.READY else ConnectionState.WAITING_RECONCILE
        return ConnectionStatus(app, state, latest?.url, environments, job)
    }

    private fun branch(app: AppName) = "$BRANCH_PREFIX$app"

    /** 422 는 연결 브랜치가 이미 있다는 GitHub 응답이다(AppDefinitionOutPort.propose). 다른 도구의 422 는 호출 실패다 */
    private fun <T> tool(
        role: String,
        call: () -> T,
    ): T =
        try {
            call()
        } catch (e: ToolApiException) {
            log.warn("저장소 연결 도구 호출 실패 role={} summary={}", role, ToolFailures.summary(e))
            if (role == SOURCE_CONTROL && e.status == UNPROCESSABLE) throw ConnectInProgressException()
            throw ToolApiFailedException(role, e.status, e)
        }

    private companion object {
        val log = LoggerFactory.getLogger(ConnectAppUseCase::class.java)
        const val BRANCH_PREFIX = "telos/connect/"
        const val UNPROCESSABLE = 422
    }
}
