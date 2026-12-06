package io.telos.portal.delivery.application.port.outbound.workload

import io.telos.portal.delivery.domain.model.DeliveryScope

/**
 * 대상 클러스터 앱 네임스페이스(app-<tenant>-<app>)에서 Rollout 이 소유한 ReplicaSet 조회 (포털 런타임 조회 SA, replicasets list).
 * 점진 → 롤링 1단계(detach) 전에 정리 지연 중인 다른 리비전 Pod 가 남았는지 본다. Argo CD 리소스 API 는 ReplicaSet 에 400 이라
 * ReplicaSetImageOutPort 와 같은 이유로 런타임 조회를 쓴다. 구현은 조립 모듈 어댑터이고 런타임 조회가 꺼져 있으면 빈이 없다
 */
interface RolloutReplicaSetsOutPort {
    /**
     * 범위 환경에서 Rollout [rollout] 이 소유한(ownerReferences kind Rollout) ReplicaSet 중 이름이 [stableReplicaSet] 이 아니고
     * spec.replicas 가 0 보다 큰 것의 이름. 없으면 빈 목록, 이 환경의 조회 클러스터가 없으면 null.
     * 클러스터 API 오류(권한 없음 403 포함)는 ToolApiException
     */
    fun remaining(
        scope: DeliveryScope,
        rollout: String,
        stableReplicaSet: String,
    ): List<String>?
}
