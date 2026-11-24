package io.telos.portal.provisioner.application.port.inbound.reconcile

import io.telos.portal.provisioner.domain.model.AppName
import io.telos.portal.provisioner.domain.model.TenantId

/** 앱 대조 요청. dryRun 이면 차이만 보고하고 적용하지 않는다 */
data class ReconcileAppCommand(
    val tenant: TenantId,
    val app: AppName,
    val dryRun: Boolean,
)
