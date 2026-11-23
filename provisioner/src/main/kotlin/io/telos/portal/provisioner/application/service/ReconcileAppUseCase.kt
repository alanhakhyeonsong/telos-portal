package io.telos.portal.provisioner.application.service

import io.telos.portal.provisioner.ProvisionerEnabled
import io.telos.portal.provisioner.application.port.inbound.reconcile.ReconcileAppInPort
import io.telos.portal.provisioner.application.port.outbound.catalog.TenantCatalogOutPort
import io.telos.portal.provisioner.application.service.step.AppNamespaceStep
import io.telos.portal.provisioner.application.service.step.CiPipelineStep
import io.telos.portal.provisioner.application.service.step.SourceRepositoryStep
import io.telos.portal.provisioner.application.service.step.StepRunner.runSteps
import io.telos.portal.provisioner.domain.exception.ProvisionerErrorCode
import io.telos.portal.provisioner.domain.model.AppName
import io.telos.portal.provisioner.domain.model.ReconcileFailure
import io.telos.portal.provisioner.domain.model.ReconcileReport
import io.telos.portal.provisioner.domain.model.ReconcileStep
import io.telos.portal.provisioner.domain.model.ReconcileTarget
import io.telos.portal.provisioner.domain.model.TenantId
import org.springframework.stereotype.Service

@Service
@ProvisionerEnabled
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
