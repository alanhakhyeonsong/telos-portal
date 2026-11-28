package io.telos.portal.delivery.application.service

import io.telos.portal.delivery.DeliveryPollEnabled
import io.telos.portal.delivery.application.port.inbound.app.AppKey
import io.telos.portal.delivery.application.port.inbound.build.BuildSourceInPort
import io.telos.portal.delivery.application.port.inbound.build.BuildSourceResult
import io.telos.portal.delivery.application.port.outbound.cd.SyncStateOutPort
import io.telos.portal.delivery.application.port.outbound.ci.CiBuildOutPort
import io.telos.portal.delivery.application.port.outbound.scm.GitOpsRepositoryOutPort
import io.telos.portal.delivery.application.service.support.BuildPublishers
import io.telos.portal.delivery.application.service.support.DeployEnvPolicy
import io.telos.portal.delivery.application.service.support.PollSettings
import io.telos.portal.delivery.application.service.support.ToolCalls
import org.springframework.stereotype.Service

/**
 * 빌드 출처 판정. 게시한 앱은 배포 기록 갱신(DeliveryReconciler)과 같은 규칙(BuildPublishers)으로 찾는다.
 * 자기 Job 이 있는 앱(대부분)은 CI 도구 한 번만 묻는다
 */
@Service
@DeliveryPollEnabled
class BuildSourceUseCase(
    private val builds: CiBuildOutPort,
    private val syncStates: SyncStateOutPort,
    private val gitops: GitOpsRepositoryOutPort,
    private val deployEnvPolicy: DeployEnvPolicy,
    private val settings: PollSettings,
) : BuildSourceInPort {
    override fun source(app: AppKey): BuildSourceResult {
        if (ToolCalls.call(ToolCalls.CI_ENGINE) { builds.jobExists(app.tenant, app.app) }) return BuildSourceResult(true, null)
        val state = ToolCalls.call(ToolCalls.GITOPS_CD) { syncStates.applications(app.tenant, app.app) }.let(deployEnvPolicy::pick)
        val revision = state?.revision ?: return BuildSourceResult(false, null)
        val image = ToolCalls.call(ToolCalls.SOURCE_CONTROL) { gitops.deployedImage(state.repository, state.scope, revision) }
        val publisher = BuildPublishers.publisher(app.tenant, settings.ciBranch, image?.buildId)?.takeIf { it != app.app }
        return BuildSourceResult(false, publisher)
    }
}
