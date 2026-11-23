package io.telos.portal.provisioner.application.service

import io.telos.portal.provisioner.application.port.inbound.ReconcileTenantInPort
import io.telos.portal.provisioner.application.port.outbound.TenantCatalogOutPort
import io.telos.portal.provisioner.application.service.components.BuildNamespaceStep
import io.telos.portal.provisioner.application.service.components.GitOpsRepositoryStep
import io.telos.portal.provisioner.application.service.components.IdentityStep
import io.telos.portal.provisioner.application.service.components.RegistryStep
import io.telos.portal.provisioner.application.service.components.SigningAndAccessStep
import io.telos.portal.provisioner.application.service.components.StepRunner.runSteps
import io.telos.portal.provisioner.application.service.components.TargetClusterStep
import io.telos.portal.provisioner.domain.exception.ProvisionerErrorCode
import io.telos.portal.provisioner.domain.model.ReconcileFailure
import io.telos.portal.provisioner.domain.model.ReconcileReport
import io.telos.portal.provisioner.domain.model.ReconcileStep
import io.telos.portal.provisioner.domain.model.ReconcileTarget
import io.telos.portal.provisioner.domain.model.TenantId

class ReconcileTenantUseCase(
    private val catalog: TenantCatalogOutPort,
    private val identity: IdentityStep,
    private val registry: RegistryStep,
    private val signing: SigningAndAccessStep,
    private val targetCluster: TargetClusterStep,
    private val buildNamespace: BuildNamespaceStep,
    private val gitops: GitOpsRepositoryStep,
) : ReconcileTenantInPort {
    override fun reconcile(
        tenant: TenantId,
        dryRun: Boolean,
    ): ReconcileReport {
        val target = ReconcileTarget.Tenant(tenant)
        val spec =
            catalog.findTenant(tenant)
                ?: return ReconcileReport(
                    target,
                    dryRun,
                    emptyList(),
                    ReconcileFailure(ReconcileStep.IDENTITY, ProvisionerErrorCode.TENANT_NOT_FOUND, "tenants/$tenant.yaml 이 없다"),
                )
        return runSteps(
            target,
            dryRun,
            listOf(
                ReconcileStep.IDENTITY to { identity.run(spec, dryRun) },
                ReconcileStep.CONTAINER_REGISTRY to { registry.run(spec, dryRun) },
                ReconcileStep.SECRETS to { signing.run(spec, dryRun) },
                ReconcileStep.TARGET_CLUSTER to { targetCluster.run(spec, dryRun) },
                ReconcileStep.BUILD_NAMESPACE to { buildNamespace.run(spec, dryRun) },
                ReconcileStep.GITOPS_REPOSITORY to { gitops.run(spec, dryRun) },
            ),
        )
    }
}
