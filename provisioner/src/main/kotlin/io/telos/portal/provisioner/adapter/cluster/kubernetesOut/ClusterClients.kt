package io.telos.portal.provisioner.adapter.cluster.kubernetesOut

import io.telos.portal.common.kubernetes.ClusterClient

/**
 * CLUSTER_ID → 클러스터 클라이언트. Map 을 그대로 빈으로 두면 Spring 이 같은 타입 빈 전체를 이름 맵으로 주입하므로 감싼다.
 * 조립 설정(ProvisionerToolsConfig)이 프로비저너 kubeconfig 로 만든다
 */
class ClusterClients(
    val byCluster: Map<String, ClusterClient>,
)
