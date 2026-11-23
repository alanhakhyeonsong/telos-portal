package io.telos.portal.provisioner.application.port.inbound.reconcile

import io.telos.portal.provisioner.domain.model.AppName
import io.telos.portal.provisioner.domain.model.ReconcileReport
import io.telos.portal.provisioner.domain.model.TenantId

/** 앱 대조 (5-4 계획서 B). */
interface ReconcileAppInPort {
    fun reconcile(
        tenant: TenantId,
        app: AppName,
        dryRun: Boolean,
    ): ReconcileReport
}
