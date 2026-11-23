package io.telos.portal.provisioner.adapter.secrets.openbaoOut

import io.telos.portal.common.openbao.OpenBaoClient
import io.telos.portal.provisioner.ProvisionerEnabled
import io.telos.portal.provisioner.application.port.outbound.secrets.MachineRole
import io.telos.portal.provisioner.application.port.outbound.secrets.SecretsOutPort
import org.springframework.stereotype.Component

/** OpenBao 구현. 클러스터 머신 인증 마운트는 jwt-telos-<CLUSTER_ID> (ADR 0016), 서명 키는 ecdsa-p256 (5-2) */
@Component
@ProvisionerEnabled
class OpenBaoSecretsAdapter(
    private val client: OpenBaoClient,
) : SecretsOutPort {
    override fun read(path: String): Map<String, String>? = client.kvRead(path)

    override fun write(
        path: String,
        data: Map<String, String>,
    ) = client.kvWrite(path, data)

    override fun signingKeyExists(name: String): Boolean = client.transitKeyExists(name)

    override fun createSigningKey(name: String) = client.createTransitKey(name, SIGNING_KEY_TYPE)

    override fun signingPublicKey(name: String): String? = client.transitLatestPublicKey(name)

    override fun readPolicy(name: String): String? = client.readPolicy(name)

    override fun writePolicy(
        name: String,
        body: String,
    ) = client.writePolicy(name, body)

    @Suppress("UNCHECKED_CAST")
    override fun readMachineRole(
        cluster: String,
        role: String,
    ): MachineRole? =
        client.readJwtRole(mount(cluster), role)?.let {
            MachineRole(
                boundSubject = it["bound_subject"] as? String ?: "",
                boundAudiences = it["bound_audiences"] as? List<String> ?: emptyList(),
                policies = it["token_policies"] as? List<String> ?: emptyList(),
                tokenTtlSeconds = it["token_ttl"] as? Long ?: 0,
            )
        }

    override fun writeMachineRole(
        cluster: String,
        role: String,
        spec: MachineRole,
    ) = client.writeJwtRole(
        mount(cluster),
        role,
        mapOf(
            "role_type" to "jwt",
            "user_claim" to "sub",
            "bound_subject" to spec.boundSubject,
            "bound_audiences" to spec.boundAudiences,
            "token_policies" to spec.policies,
            "token_ttl" to spec.tokenTtlSeconds,
            "token_max_ttl" to spec.tokenTtlSeconds,
        ),
    )

    private companion object {
        const val SIGNING_KEY_TYPE = "ecdsa-p256"

        fun mount(cluster: String) = "jwt-telos-$cluster"
    }
}
