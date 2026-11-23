package io.telos.portal.provisioner.application.port.inbound

import io.telos.portal.provisioner.domain.model.AppName
import io.telos.portal.provisioner.domain.model.ReconcileAllReport
import io.telos.portal.provisioner.domain.model.ReconcileReport
import io.telos.portal.provisioner.domain.model.TenantId

/** 테넌트 대조 (5-4 계획서 A). dryRun 이면 차이만 보고하고 적용하지 않는다. */
interface ReconcileTenantInPort {
    fun reconcile(
        tenant: TenantId,
        dryRun: Boolean,
    ): ReconcileReport
}

/** 앱 대조 (5-4 계획서 B). */
interface ReconcileAppInPort {
    fun reconcile(
        tenant: TenantId,
        app: AppName,
        dryRun: Boolean,
    ): ReconcileReport
}

/** 전체 대조 (5-4 계획서 C). make provision 이 부른다. */
interface ReconcileAllInPort {
    fun reconcileAll(dryRun: Boolean): ReconcileAllReport
}
