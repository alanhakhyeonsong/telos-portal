package io.telos.portal.provisioner.application.service

import io.telos.portal.provisioner.ProvisionerEnabled
import io.telos.portal.provisioner.application.port.inbound.reconcile.ReconcileAllInPort
import io.telos.portal.provisioner.application.port.inbound.reconcile.ReconcileAppCommand
import io.telos.portal.provisioner.application.port.inbound.reconcile.ReconcileAppInPort
import io.telos.portal.provisioner.application.port.inbound.reconcile.ReconcileTenantInPort
import io.telos.portal.provisioner.application.port.outbound.catalog.TenantCatalogOutPort
import io.telos.portal.provisioner.domain.model.ReconcileAllReport
import io.telos.portal.provisioner.domain.model.ReconcileReport
import org.springframework.stereotype.Service

/** 전체 대조 (make provision). 하나가 실패해도 나머지는 계속한다 */
@Service
@ProvisionerEnabled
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
            if (tenantReport.succeeded) {
                catalog.listApps(tenant).forEach {
                    reports +=
                        apps.reconcile(ReconcileAppCommand(tenant.id, it.name, dryRun))
                }
            }
        }
        return ReconcileAllReport(dryRun, reports)
    }
}
