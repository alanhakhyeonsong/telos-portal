package io.telos.portal.delivery.adapter.platform.restIn

import io.telos.portal.delivery.application.port.inbound.platform.TenantOverview

/** 운영 > 테넌트 목록 한 줄. gitopsRepository 는 owner/name 이다 */
data class TenantResponse(
    val tenant: String,
    val gitopsRepository: String,
    val environments: List<String>,
    val apps: Int,
) {
    companion object {
        fun from(t: TenantOverview) = TenantResponse(t.tenant.value, t.gitopsRepository.toString(), t.environments.map { it.value }, t.apps)
    }
}
