package io.telos.portal.provisioner.application.service.step

import io.telos.portal.provisioner.ProvisionerEnabled
import io.telos.portal.provisioner.application.port.outbound.cluster.ClusterOutPort
import io.telos.portal.provisioner.application.service.support.Manifests
import io.telos.portal.provisioner.application.service.support.ProvisionerSettings
import io.telos.portal.provisioner.domain.exception.ProvisionerErrorCode
import io.telos.portal.provisioner.domain.exception.ReconcileStepException
import io.telos.portal.provisioner.domain.model.ReconcileStep
import io.telos.portal.provisioner.domain.model.StepResult
import io.telos.portal.provisioner.domain.model.TenantSpec
import org.springframework.stereotype.Component

/** 빌드 네임스페이스 ConfigMap telos-build-sources. 네임스페이스는 GitOps 가 만든다(없으면 실패) */
@Component
@ProvisionerEnabled
class BuildNamespaceStep(
    private val cluster: ClusterOutPort,
    private val settings: ProvisionerSettings,
) {
    fun run(
        tenant: TenantSpec,
        dryRun: Boolean,
    ): StepResult {
        val changes = StepChanges(ReconcileStep.BUILD_NAMESPACE)
        val ns = "telos-build-${tenant.id}"
        if (!cluster.namespaceExists(settings.managementCluster, ns)) {
            throw ReconcileStepException(ProvisionerErrorCode.BUILD_NAMESPACE_NOT_READY, "$ns 가 없다 (GitOps build-namespaces 동기화 확인)")
        }
        val data =
            linkedMapOf(
                "REGISTRY_HOST" to settings.registryHost,
                "REGISTRY_PROJECT" to tenant.id.value,
                "ca.crt" to settings.caCertificate,
                "buildkitd.toml" to "[registry.\"${settings.registryHost}\"]\n  ca = [\"/etc/telos/ca.crt\"]\n",
            )
        tenant.gitopsRepo?.let {
            data["GITOPS_REPO"] = it
            data["GITOPS_BRANCH"] = settings.gitopsBranch
            data["DEPLOY_ENV"] = settings.deployEnvOf(tenant)
            data["ssh_known_hosts"] = settings.knownHosts
        }
        val manifest =
            mapOf(
                "apiVersion" to "v1",
                "kind" to "ConfigMap",
                "metadata" to
                    Manifests.meta(
                        "telos-build-sources",
                        ns,
                        mapOf(
                            Manifests.TENANT to tenant.id.value,
                            Manifests.MANAGED_BY to Manifests.MANAGER,
                        ),
                    ),
                "data" to data,
            )
        changes.record("ConfigMap $ns/telos-build-sources", cluster.apply(settings.managementCluster, manifest, dryRun))
        return changes.result()
    }
}
