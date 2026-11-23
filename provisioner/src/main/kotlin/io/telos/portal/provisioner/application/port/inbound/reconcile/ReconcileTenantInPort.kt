package io.telos.portal.provisioner.application.port.inbound.reconcile

import io.telos.portal.provisioner.domain.model.ReconcileReport
import io.telos.portal.provisioner.domain.model.TenantId

/** 테넌트 대조 (5-4 계획서 A). dryRun 이면 차이만 보고하고 적용하지 않는다. */
interface ReconcileTenantInPort {
    fun reconcile(
        tenant: TenantId,
        dryRun: Boolean,
    ): ReconcileReport
}
