package io.telos.portal.bridge

import io.fabric8.kubernetes.client.KubernetesClientException
import io.telos.portal.common.http.ToolApiException
import io.telos.portal.delivery.DeliveryPollEnabled
import io.telos.portal.delivery.application.port.outbound.workload.RolloutReplicaSetsOutPort
import io.telos.portal.delivery.domain.model.DeliveryScope
import io.telos.portal.runtime.RuntimeEnabled
import io.telos.portal.runtime.adapter.common.config.RuntimeClusters
import org.springframework.stereotype.Component

/**
 * 도메인 모듈 사이 연결 (조립 모듈): delivery 의 RolloutReplicaSetsOutPort(점진 → 롤링 전환 전 정리 대기 확인)를 runtime 모듈의
 * 대상 클러스터 조회 클라이언트(RuntimeClusters, 포털 런타임 조회 SA)로 구현한다. 그 SA 는 팀 앱 네임스페이스 replicasets 를 이미 목록 조회한다.
 * 런타임 조회가 켜진 실행에만 빈이 있고, 없으면 delivery 는 확인하지 못했다는 경고만 낸다.
 * 클러스터 API 오류 원문은 넘기지 않는다(메서드·경로·상태만, CLAUDE.md §5)
 */
@Component
@DeliveryPollEnabled
@RuntimeEnabled
class RuntimeRolloutReplicaSetsAdapter(
    private val clusters: RuntimeClusters,
) : RolloutReplicaSetsOutPort {
    override fun remaining(
        scope: DeliveryScope,
        rollout: String,
        stableReplicaSet: String,
    ): List<String>? {
        val reader = clusters[scope.environment.value] ?: return null
        // 앱 네임스페이스 이름 규칙 (ADR 0008): 팀·앱 ID 는 검증된 VO
        val namespace = "app-${scope.tenant}-${scope.app}"
        return try {
            reader
                .replicaSets(namespace)
                .filter { it.ownerKind == ROLLOUT_KIND && it.owner == rollout && it.name != stableReplicaSet && it.replicas > 0 }
                .map { it.name }
        } catch (e: KubernetesClientException) {
            throw ToolApiException("GET", "/apis/apps/v1/namespaces/$namespace/replicasets", e.code)
        }
    }

    private companion object {
        const val ROLLOUT_KIND = "Rollout"
    }
}
