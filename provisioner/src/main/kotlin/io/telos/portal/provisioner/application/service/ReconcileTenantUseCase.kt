package io.telos.portal.provisioner.application.service

import io.telos.portal.provisioner.ProvisionerEnabled
import io.telos.portal.provisioner.application.port.inbound.reconcile.ReconcileTenantInPort
import io.telos.portal.provisioner.application.port.outbound.catalog.TenantCatalogOutPort
import io.telos.portal.provisioner.application.service.step.BuildNamespaceStep
import io.telos.portal.provisioner.application.service.step.GitOpsRepositoryStep
import io.telos.portal.provisioner.application.service.step.IdentityStep
import io.telos.portal.provisioner.application.service.step.RegistryStep
import io.telos.portal.provisioner.application.service.step.SigningAndAccessStep
import io.telos.portal.provisioner.application.service.step.StepRunner.runSteps
import io.telos.portal.provisioner.application.service.step.TargetClusterStep
import io.telos.portal.provisioner.domain.exception.ProvisionerErrorCode
import io.telos.portal.provisioner.domain.model.ReconcileFailure
import io.telos.portal.provisioner.domain.model.ReconcileReport
import io.telos.portal.provisioner.domain.model.ReconcileStep
import io.telos.portal.provisioner.domain.model.ReconcileTarget
import io.telos.portal.provisioner.domain.model.TenantId
import org.springframework.stereotype.Service

@Service
@ProvisionerEnabled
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
