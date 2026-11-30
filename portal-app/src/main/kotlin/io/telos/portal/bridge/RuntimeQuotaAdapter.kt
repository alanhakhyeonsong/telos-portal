package io.telos.portal.bridge

import io.fabric8.kubernetes.client.KubernetesClientException
import io.telos.portal.common.http.ToolApiException
import io.telos.portal.delivery.DeliveryPollEnabled
import io.telos.portal.delivery.application.port.outbound.quota.NamespaceCapacity
import io.telos.portal.delivery.application.port.outbound.quota.QuotaOutPort
import io.telos.portal.delivery.domain.model.DeliveryScope
import io.telos.portal.delivery.domain.model.QuotaUsage
import io.telos.portal.delivery.domain.model.WorkloadFootprint
import io.telos.portal.runtime.RuntimeEnabled
import io.telos.portal.runtime.adapter.common.config.RuntimeClusters
import org.springframework.stereotype.Component

/**
 * 도메인 모듈 사이 연결 (조립 모듈): delivery 의 QuotaOutPort(블루그린 쿼터 경고, PD-D7)를 runtime 모듈의 대상 클러스터 조회 클라이언트
 * (RuntimeClusters, 포털 런타임 조회 SA, KV platform/portal/runtime/<clusterId>)로 구현한다. delivery 는 runtime 을 모르므로 두 모듈을 아는 portal-app 에 둔다.
 * 런타임 조회가 켜진 실행에만 빈이 있고, 없으면 delivery 는 "확인 못함" 경고로 진행한다.
 * 그 SA 의 resourcequotas·rollouts 읽기는 telos-platform 이 더한다. 권한이 없으면 403 을 ToolApiException 으로 넘긴다.
 * 클러스터 API 오류 원문은 넘기지 않는다(메서드·경로·상태만, CLAUDE.md §5)
 */
@Component
@DeliveryPollEnabled
@RuntimeEnabled
class RuntimeQuotaAdapter(
    private val clusters: RuntimeClusters,
) : QuotaOutPort {
    override fun capacity(scope: DeliveryScope): NamespaceCapacity? {
        val reader = clusters[scope.environment.value] ?: return null
        // 앱 네임스페이스 이름 규칙 (ADR 0008): 팀·앱 ID 는 검증된 VO 다
        val namespace = "app-${scope.tenant}-${scope.app}"
        val quotas =
            call("/api/v1/namespaces/$namespace/resourcequotas") {
                reader.resourceQuotas(namespace).map { QuotaUsage(it.name, it.hard, it.used) }
            }
        val workload =
            call("/apis/apps/v1/namespaces/$namespace/deployments/${scope.app}") {
                reader.workload(namespace, scope.app.value)?.let {
                    WorkloadFootprint(it.replicas, it.cpuRequest, it.memoryRequest, it.cpuLimit, it.memoryLimit)
                }
            }
        return NamespaceCapacity(workload, quotas)
    }

    private fun <T> call(
        path: String,
        block: () -> T,
    ): T =
        try {
            block()
        } catch (e: KubernetesClientException) {
            throw ToolApiException("GET", path, e.code)
        }
}
