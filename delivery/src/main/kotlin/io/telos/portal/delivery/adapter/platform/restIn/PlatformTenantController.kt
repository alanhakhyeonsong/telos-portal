package io.telos.portal.delivery.adapter.platform.restIn

import io.telos.portal.authz.adapter.common.web.AccessGuard
import io.telos.portal.common.web.CursorPage
import io.telos.portal.delivery.DeliveryEnabled
import io.telos.portal.delivery.application.port.inbound.platform.ListTenantsInPort
import io.telos.portal.delivery.domain.exception.ToolsDisabledException
import org.springframework.beans.factory.ObjectProvider
import org.springframework.beans.factory.annotation.Value
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.security.oauth2.core.oidc.user.OidcUser
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RestController

/**
 * 운영 > 테넌트 목록 (5-5 P5g, design.md §3.13.5 운영 영역). platform:Read 를 trn:telos:<mgmt>:*:platform/tenants 에 판정한다.
 * 운영자 전용이고 팀 바인딩으로는 열리지 않는다(평가기가 platform 제품을 플랫폼 바인딩에서만 켠다).
 * 테넌트 수가 적어 한 쪽으로 주고 nextCursor 는 늘 null 이다(목록 응답 모양은 다른 목록과 같다)
 */
@RestController
@DeliveryEnabled
class PlatformTenantController(
    private val guard: AccessGuard,
    private val tenants: ObjectProvider<ListTenantsInPort>,
    @param:Value("\${telos.portal.delivery.management-cluster:mgmt}") private val managementCluster: String,
) {
    @GetMapping("/api/platform/tenants")
    fun tenants(
        @AuthenticationPrincipal user: OidcUser,
    ): CursorPage<TenantResponse> {
        guard.require(user, PLATFORM_READ, "trn:telos:$managementCluster:*:platform/tenants")
        val port = tenants.ifAvailable ?: throw ToolsDisabledException()
        return CursorPage(port.tenants().map(TenantResponse::from), null)
    }

    private companion object {
        const val PLATFORM_READ = "platform:Read"
    }
}
