package io.telos.portal.provisioner.application.service.step

import io.telos.portal.provisioner.ProvisionerEnabled
import io.telos.portal.provisioner.application.port.outbound.cluster.ClusterOutPort
import io.telos.portal.provisioner.application.service.support.Manifests
import io.telos.portal.provisioner.application.service.support.ProvisionerSettings
import io.telos.portal.provisioner.application.service.support.RepositoryConnector
import io.telos.portal.provisioner.domain.model.ReconcileOutcome
import io.telos.portal.provisioner.domain.model.ReconcileStep
import io.telos.portal.provisioner.domain.model.StepResult
import io.telos.portal.provisioner.domain.model.TenantSpec
import org.springframework.stereotype.Component

/** 테넌트 GitOps 저장소 연결: Argo CD 읽기 key, CI 게시 key, Argo CD 저장소 ExternalSecret */
@Component
@ProvisionerEnabled
class GitOpsRepositoryStep(
    private val connector: RepositoryConnector,
    private val cluster: ClusterOutPort,
    private val settings: ProvisionerSettings,
) {
    fun run(
        tenant: TenantSpec,
        dryRun: Boolean,
    ): StepResult {
        val changes = StepChanges(ReconcileStep.GITOPS_REPOSITORY)
        val url =
            tenant.gitopsRepo ?: return StepResult(
                ReconcileStep.GITOPS_REPOSITORY,
                ReconcileOutcome.SKIPPED,
                "tenants 파일에 gitopsRepo 가 없다",
            )
        val t = tenant.id.value
        val (repo, note) = connector.check(url)
        val readTitle = "telos-${settings.profile}-argocd (read-only)"
        connector.ensureDeployKey(
            repo,
            "tenants/$t/gitops-repository/argocd-read",
            "sshPrivateKey",
            trailingNewline = false,
            title = readTitle,
            comment = readTitle,
            readOnly = true,
            extra = mapOf("type" to "git", "url" to url),
            dryRun = dryRun,
            changes = changes,
        )
        val ciTitle = "telos-${settings.profile}-ci-publish (write)"
        connector.ensureDeployKey(
            repo,
            "tenants/$t/gitops-repository/ci",
            "ssh-privatekey",
            trailingNewline = true,
            title = ciTitle,
            comment = ciTitle,
            readOnly = false,
            extra = emptyMap(),
            dryRun = dryRun,
            changes = changes,
        )
        val es =
            Manifests.externalSecret(
                name = "repo-gitops-$t",
                namespace = "telos-argocd",
                store = "openbao-platform",
                kvPath = "tenants/$t/gitops-repository/argocd-read",
                secretType = "Opaque",
                targetLabels = mapOf("argocd.argoproj.io/secret-type" to "repository", Manifests.TENANT to t),
                refreshInterval = settings.esRefreshInterval,
            )
        changes.record("ExternalSecret telos-argocd/repo-gitops-$t", cluster.apply(settings.managementCluster, es, dryRun))
        return changes.result(note)
    }
}
