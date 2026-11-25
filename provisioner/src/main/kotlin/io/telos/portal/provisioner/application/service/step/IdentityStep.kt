package io.telos.portal.provisioner.application.service.step

import io.telos.portal.provisioner.ProvisionerEnabled
import io.telos.portal.provisioner.application.port.outbound.identity.IdentityOutPort
import io.telos.portal.provisioner.application.service.support.ProvisionerSettings
import io.telos.portal.provisioner.domain.model.ReconcileStep
import io.telos.portal.provisioner.domain.model.StepResult
import io.telos.portal.provisioner.domain.model.TenantSpec
import org.springframework.stereotype.Component

/**
 * 팀 그룹 tenant-<id> (D1)와 운영자 팀 소속 (2026-11-25 결정, settings.operatorTeams). 사용자 구성원은 다루지 않는다.
 * 운영자 소속은 넣기만 하고 빼지 않는다. 프로비저너 신원은 현재 소속을 읽지 못해(Users view 없음) 매번 멱등 추가하고,
 * 그룹을 새로 만들 때만 변경으로 보고한다(두 번째 실행 변경 0)
 */
@Component
@ProvisionerEnabled
class IdentityStep(
    private val identity: IdentityOutPort,
    private val settings: ProvisionerSettings,
) {
    fun run(
        tenant: TenantSpec,
        dryRun: Boolean,
    ): StepResult {
        val changes = StepChanges(ReconcileStep.IDENTITY)
        val name = "tenant-${tenant.id}"
        val description = "telos-managed tenant=${tenant.id}"
        val operators = settings.operatorsOf(tenant)
        val found = identity.findGroup(name)
        val group =
            when {
                found == null -> {
                    changes.created("그룹 $name")
                    if (operators.isNotEmpty()) changes.created("운영자 소속 ${operators.size}명")
                    if (dryRun) null else identity.createGroup(name, description)
                }
                found.description != description -> {
                    if (!dryRun) identity.updateGroupDescription(found, description)
                    changes.updated("그룹 $name 설명")
                    found
                }
                else -> found
            }
        if (!dryRun && group != null) operators.forEach { identity.addMember(group, it) }
        return changes.result()
    }
}
