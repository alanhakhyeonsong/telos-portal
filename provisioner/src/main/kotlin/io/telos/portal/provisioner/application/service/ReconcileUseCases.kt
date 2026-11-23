package io.telos.portal.provisioner.application.service

import io.telos.portal.provisioner.application.port.inbound.ReconcileAllInPort
import io.telos.portal.provisioner.application.port.inbound.ReconcileAppInPort
import io.telos.portal.provisioner.application.port.inbound.ReconcileTenantInPort
import io.telos.portal.provisioner.application.port.outbound.TenantCatalogOutPort
import io.telos.portal.provisioner.application.service.components.AppNamespaceStep
import io.telos.portal.provisioner.application.service.components.BuildNamespaceStep
import io.telos.portal.provisioner.application.service.components.CiPipelineStep
import io.telos.portal.provisioner.application.service.components.GitOpsRepositoryStep
import io.telos.portal.provisioner.application.service.components.IdentityStep
import io.telos.portal.provisioner.application.service.components.RegistryStep
import io.telos.portal.provisioner.application.service.components.SigningAndAccessStep
import io.telos.portal.provisioner.application.service.components.SourceRepositoryStep
import io.telos.portal.provisioner.application.service.components.StepRunner.runSteps
import io.telos.portal.provisioner.application.service.components.TargetClusterStep
import io.telos.portal.provisioner.domain.exception.ProvisionerErrorCode
import io.telos.portal.provisioner.domain.model.AppName
import io.telos.portal.provisioner.domain.model.ReconcileAllReport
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

class ReconcileAppUseCase(
    private val catalog: TenantCatalogOutPort,
    private val source: SourceRepositoryStep,
    private val ci: CiPipelineStep,
    private val namespaces: AppNamespaceStep,
) : ReconcileAppInPort {
    override fun reconcile(
        tenant: TenantId,
        app: AppName,
        dryRun: Boolean,
    ): ReconcileReport {
        val target = ReconcileTarget.App(tenant, app)

        fun fail(
            code: ProvisionerErrorCode,
            message: String,
        ) = ReconcileReport(target, dryRun, emptyList(), ReconcileFailure(ReconcileStep.SOURCE_REPOSITORY, code, message))
        val tenantSpec = catalog.findTenant(tenant) ?: return fail(ProvisionerErrorCode.TENANT_NOT_FOUND, "tenants/$tenant.yaml 이 없다")
        val spec = catalog.findApp(tenantSpec, app) ?: return fail(ProvisionerErrorCode.TENANT_NOT_FOUND, "apps/$app/app.yaml 이 없다")
        if (tenant.value !in spec.owners) return fail(ProvisionerErrorCode.APP_OWNER_MISMATCH, "app.yaml owners 에 $tenant 가 없다")
        return runSteps(
            target,
            dryRun,
            listOf(
                ReconcileStep.SOURCE_REPOSITORY to { source.run(spec, dryRun) },
                ReconcileStep.CI_PIPELINE to { ci.run(spec, dryRun) },
                ReconcileStep.APP_NAMESPACE to { namespaces.run(spec, dryRun) },
            ),
        )
    }
}

/** 전체 대조 (make provision). 하나가 실패해도 나머지는 계속한다 */
class ReconcileAllUseCase(
    private val catalog: TenantCatalogOutPort,
    private val tenants: ReconcileTenantInPort,
    private val apps: ReconcileAppInPort,
) : ReconcileAllInPort {
    override fun reconcileAll(dryRun: Boolean): ReconcileAllReport {
        val reports = mutableListOf<ReconcileReport>()
        catalog.listTenants().forEach { tenant ->
            val tenantReport = tenants.reconcile(tenant.id, dryRun)
            reports += tenantReport
            if (tenantReport.succeeded) catalog.listApps(tenant).forEach { reports += apps.reconcile(tenant.id, it.name, dryRun) }
        }
        return ReconcileAllReport(dryRun, reports)
    }
}
