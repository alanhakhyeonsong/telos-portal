package io.telos.portal.provisioner.application.service.step

import io.telos.portal.provisioner.ProvisionerEnabled
import io.telos.portal.provisioner.application.service.support.ProvisionerSettings
import io.telos.portal.provisioner.application.service.support.RepositoryConnector
import io.telos.portal.provisioner.domain.model.AppSpec
import io.telos.portal.provisioner.domain.model.ReconcileOutcome
import io.telos.portal.provisioner.domain.model.ReconcileStep
import io.telos.portal.provisioner.domain.model.StepResult
import org.springframework.stereotype.Component

/**
 * 앱 소스 저장소 연결 (D2 source.repo): Jenkins 읽기 deploy key 와 KV tenants/<t>/source-control/<a>.
 * Jenkins 는 이 키를 Controller 마운트가 아니라 앱 JCasC 조각(CiPipelineStep)의 Job DSL 이 KV 에서 읽는다 (5-4 P7).
 * 그래서 ExternalSecret telos-jenkins/scm-<t>-<a> 는 더 만들지 않는다
 */
@Component
@ProvisionerEnabled
class SourceRepositoryStep(
    private val connector: RepositoryConnector,
    private val settings: ProvisionerSettings,
) {
    fun run(
        app: AppSpec,
        dryRun: Boolean,
    ): StepResult {
        val url =
            app.sourceRepo
                ?: return StepResult(ReconcileStep.SOURCE_REPOSITORY, ReconcileOutcome.SKIPPED, "app.yaml 에 source.repo 가 없다 (D2)")
        CiPipelineStep.safeRepository(url)
        val changes = StepChanges(ReconcileStep.SOURCE_REPOSITORY)
        val (repo, note) = connector.check(url)
        val t = app.tenant.value
        val a = app.name.value
        connector.ensureDeployKey(
            repo,
            "tenants/$t/source-control/$a",
            "ssh-privatekey",
            trailingNewline = false,
            title = "telos-${settings.profile}-jenkins (read-only)",
            comment = "telos-${settings.profile}-jenkins-$t-$a (read-only)",
            readOnly = true,
            extra = emptyMap(),
            dryRun = dryRun,
            changes = changes,
        )
        return changes.result(note)
    }
}
