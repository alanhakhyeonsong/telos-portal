package io.telos.portal.provisioner.adapter.cluster.kubernetesOut

import io.telos.portal.common.kubernetes.ApplyResult
import io.telos.portal.common.kubernetes.ClusterClient
import io.telos.portal.provisioner.ProvisionerEnabled
import io.telos.portal.provisioner.application.port.outbound.cluster.ApplyOutcome
import io.telos.portal.provisioner.application.port.outbound.cluster.ClusterOutPort
import io.telos.portal.provisioner.application.port.outbound.cluster.ResourceRef
import org.springframework.stereotype.Component

/** CLUSTER_ID 별 클러스터 클라이언트. 인벤토리에 없는 클러스터 ID 는 거부한다 (CLAUDE.md 클러스터 접근 규칙). */
@Component
@ProvisionerEnabled
class KubernetesClusterAdapter(
    clusterClients: ClusterClients,
) : ClusterOutPort {
    private val clients: Map<String, ClusterClient> = clusterClients.byCluster

    override fun namespaceExists(
        cluster: String,
        name: String,
    ): Boolean = client(cluster).namespaceExists(name)

    override fun get(
        cluster: String,
        ref: ResourceRef,
    ): Map<String, Any?>? = client(cluster).get(ref.apiVersion, ref.kind, ref.name, ref.namespace)

    override fun apply(
        cluster: String,
        manifest: Map<String, Any?>,
        dryRun: Boolean,
        owner: String?,
    ): ApplyOutcome =
        when (client(cluster).apply(manifest, dryRun, owner?.let { "${ClusterClient.FIELD_MANAGER}-$it" } ?: ClusterClient.FIELD_MANAGER)) {
            ApplyResult.CREATED -> ApplyOutcome.CREATED
            ApplyResult.UPDATED -> ApplyOutcome.UPDATED
            ApplyResult.UNCHANGED -> ApplyOutcome.UNCHANGED
        }

    private fun client(cluster: String): ClusterClient =
        clients[cluster] ?: throw IllegalArgumentException("설정에 없는 클러스터다: $cluster (인벤토리 CLUSTER_ID 만 쓴다)")
}
