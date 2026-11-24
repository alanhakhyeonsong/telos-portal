package io.telos.portal.provisioner.application.service.step

import io.telos.portal.provisioner.ProvisionerEnabled
import io.telos.portal.provisioner.application.port.outbound.secrets.MachineRole
import io.telos.portal.provisioner.application.port.outbound.secrets.SecretsOutPort
import io.telos.portal.provisioner.application.service.support.ProvisionerSettings
import io.telos.portal.provisioner.domain.model.ReconcileStep
import io.telos.portal.provisioner.domain.model.StepResult
import io.telos.portal.provisioner.domain.model.TenantSpec
import org.springframework.stereotype.Component

/** 테넌트 서명 키, 대상 클러스터별 ESO 정책·머신 역할 (D3). 본문은 고정 템플릿이다 */
@Component
@ProvisionerEnabled
class SigningAndAccessStep(
    private val secrets: SecretsOutPort,
    private val settings: ProvisionerSettings,
) {
    fun run(
        tenant: TenantSpec,
        dryRun: Boolean,
    ): StepResult {
        val changes = StepChanges(ReconcileStep.SECRETS)
        val t = tenant.id.value
        val key = "cosign-$t"
        if (!secrets.signingKeyExists(key)) {
            if (!dryRun) secrets.createSigningKey(key)
            changes.created("서명 키 $key")
        }
        settings.tenantObjectTargetsOf(tenant).forEach { cluster ->
            val policyName = "eso-telos-$cluster-$t"
            val body =
                "path \"kv/data/tenants/$t/container-registry/pull\" { capabilities = [\"read\"] }\n" +
                    "path \"kv/data/tenants/$t/apps/*\" { capabilities = [\"read\"] }\n"
            val current = secrets.readPolicy(policyName)
            if (current?.trim() != body.trim()) {
                if (!dryRun) secrets.writePolicy(policyName, body)
                if (current == null) changes.created("정책 $policyName") else changes.updated("정책 $policyName")
            }
            val want = MachineRole(settings.esoSubject, listOf(settings.esoAudience), listOf(policyName), settings.esoTokenTtlSeconds)
            val role = secrets.readMachineRole(cluster, "eso-$t")
            if (role != want) {
                if (!dryRun) secrets.writeMachineRole(cluster, "eso-$t", want)
                if (role == null) changes.created("머신 역할 $cluster/eso-$t") else changes.updated("머신 역할 $cluster/eso-$t")
            }
        }
        return changes.result()
    }
}
