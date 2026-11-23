package io.telos.portal.provisioner.application.service.step

import io.telos.portal.provisioner.ProvisionerEnabled
import io.telos.portal.provisioner.application.port.outbound.identity.IdentityOutPort
import io.telos.portal.provisioner.domain.model.ReconcileStep
import io.telos.portal.provisioner.domain.model.StepResult
import io.telos.portal.provisioner.domain.model.TenantSpec
import org.springframework.stereotype.Component

/** 팀 그룹 tenant-<id> (D1). 구성원은 5-4 에서 다루지 않는다 */
@Component
@ProvisionerEnabled
class IdentityStep(
    private val identity: IdentityOutPort,
) {
    fun run(
        tenant: TenantSpec,
        dryRun: Boolean,
    ): StepResult {
        val changes = StepChanges(ReconcileStep.IDENTITY)
        val name = "tenant-${tenant.id}"
        val description = "telos-managed tenant=${tenant.id}"
        val group = identity.findGroup(name)
        when {
            group == null -> {
                if (!dryRun) identity.createGroup(name, description)
                changes.created("그룹 $name")
            }
            group.description != description -> {
                if (!dryRun) identity.updateGroupDescription(group, description)
                changes.updated("그룹 $name 설명")
            }
        }
        return changes.result()
    }
}
