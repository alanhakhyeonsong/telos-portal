package io.telos.portal.delivery.adapter.platform.restIn

import io.telos.portal.delivery.application.port.inbound.platform.TenantOverview

/**
 * 운영 > 테넌트 목록 한 줄. gitopsRepository 는 owner/name 이고, 저장소를 쓰지 않거나 등록 중이면 null 이다.
 * state 는 REGISTERING·PREPARING·READY, pullRequestUrl 은 등록 중일 때만 값이 있다
 */
data class TenantResponse(
    val tenant: String,
    val gitopsRepository: String?,
    val environments: List<String>,
    val apps: Int,
    val state: String,
    val pullRequestUrl: String?,
) {
    companion object {
        fun from(t: TenantOverview) =
            TenantResponse(
                t.tenant.value,
                t.gitopsRepository?.toString(),
                t.environments.map { it.value },
                t.apps,
                t.state.name,
                t.pullRequestUrl,
            )
    }
}
