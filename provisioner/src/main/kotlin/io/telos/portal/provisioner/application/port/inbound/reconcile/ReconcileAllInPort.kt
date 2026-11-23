package io.telos.portal.provisioner.application.port.inbound.reconcile

import io.telos.portal.provisioner.domain.model.ReconcileAllReport

/** 전체 대조 (5-4 계획서 C). make provision 이 부른다. */
interface ReconcileAllInPort {
    fun reconcileAll(dryRun: Boolean): ReconcileAllReport
}
