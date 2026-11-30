package io.telos.portal.delivery.application.port.outbound.quota

import io.telos.portal.delivery.domain.model.QuotaUsage
import io.telos.portal.delivery.domain.model.WorkloadFootprint

/** 앱 네임스페이스의 쿼터와 앱 워크로드. 워크로드가 없으면 workload null, 쿼터가 없으면 quotas 가 빈 목록 */
data class NamespaceCapacity(
    val workload: WorkloadFootprint?,
    val quotas: List<QuotaUsage>,
)
