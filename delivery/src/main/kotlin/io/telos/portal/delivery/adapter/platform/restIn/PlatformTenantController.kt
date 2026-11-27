package io.telos.portal.delivery.adapter.platform.restIn

import io.telos.portal.authz.adapter.common.web.AccessGuard
import io.telos.portal.authz.adapter.common.web.ResourceNames
import io.telos.portal.common.web.CursorPage
import io.telos.portal.common.web.TraceIds
import io.telos.portal.delivery.DeliveryEnabled
import io.telos.portal.delivery.application.port.inbound.platform.ListTenantsInPort
import io.telos.portal.delivery.application.port.inbound.platform.RegisterTenantCommand
import io.telos.portal.delivery.application.port.inbound.platform.TenantRegistrationInPort
import io.telos.portal.delivery.application.port.inbound.platform.TenantRegistrationStatusInPort
import io.telos.portal.delivery.domain.exception.ToolsDisabledException
import io.telos.portal.delivery.domain.model.TenantId
import org.springframework.beans.factory.ObjectProvider
import org.springframework.http.ResponseEntity
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.security.oauth2.core.oidc.user.OidcUser
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.servlet.support.ServletUriComponentsBuilder

/**
 * 운영 > 테넌트 (5-5 P5g, design.md §3.13.5 운영 영역). 리소스는 trn:telos:mgmt:*:platform/tenants 다.
 * 운영자 전용이고 팀 바인딩으로는 열리지 않는다(평가기가 platform 제품을 플랫폼 바인딩에서만 켠다).
 * - 목록(platform:Read): 테넌트 수가 적어 한 쪽으로 주고 nextCursor 는 늘 null 이다. 카탈로그를 읽지 못하면 헤더 X-Telos-Catalog: UNAVAILABLE
 * - 팀 등록(platform:RegisterTenant, ADR 0032): 카탈로그 PR 을 열고 201 + 등록 상태 Location
 * - 등록 상태·폼 선택지(platform:Read)
 */
@RestController
@DeliveryEnabled
class PlatformTenantController(
    private val guard: AccessGuard,
    private val names: ResourceNames,
    private val tenants: ObjectProvider<ListTenantsInPort>,
    private val registration: ObjectProvider<TenantRegistrationInPort>,
    private val registrationStatus: ObjectProvider<TenantRegistrationStatusInPort>,
) {
    @GetMapping("/api/platform/tenants")
    fun tenants(
        @AuthenticationPrincipal user: OidcUser,
    ): ResponseEntity<CursorPage<TenantResponse>> {
        guard.require(user, PLATFORM_READ, names.platform(TENANTS))
        val port = tenants.ifAvailable ?: throw ToolsDisabledException()
        val list = port.tenants()
        val response = ResponseEntity.ok()
        if (!list.catalogAvailable) response.header(CATALOG_HEADER, CATALOG_UNAVAILABLE)
        return response.body(CursorPage(list.items.map(TenantResponse::from), null))
    }

    @GetMapping("/api/platform/tenant-registration/options")
    fun options(
        @AuthenticationPrincipal user: OidcUser,
    ): RegistrationOptionsResponse {
        guard.require(user, PLATFORM_READ, names.platform(TENANTS))
        return RegistrationOptionsResponse.from(registrationPort().options())
    }

    @PostMapping("/api/platform/tenants")
    fun register(
        @AuthenticationPrincipal user: OidcUser,
        @RequestBody body: RegistrationRequest,
    ): ResponseEntity<RegistrationResponse> {
        guard.require(user, PLATFORM_REGISTER_TENANT, names.platform(TENANTS))
        val command =
            RegisterTenantCommand(
                id = body.id,
                displayName = body.displayName,
                quotaPreset = body.quotaPreset,
                targetClusters = body.targetClusters,
                gitopsRepository = body.gitopsRepository,
                teamAdmins = body.teamAdmins,
                reason = body.reason,
                requestedBy = guard.principal(user).username,
                requestId = TraceIds.current() ?: TraceIds.newId(),
            )
        val receipt = registrationPort().register(command)
        val location =
            ServletUriComponentsBuilder
                .fromCurrentContextPath()
                .path("/api/platform/tenants/{tenant}/registration")
                .buildAndExpand(receipt.tenant.value)
                .toUri()
        return ResponseEntity.created(location).body(RegistrationResponse.from(receipt))
    }

    @GetMapping("/api/platform/tenants/{tenant}/registration")
    fun registration(
        @AuthenticationPrincipal user: OidcUser,
        @PathVariable("tenant") tenant: String,
    ): RegistrationStatusResponse {
        val id = TenantId(tenant)
        guard.require(user, PLATFORM_READ, names.platform(TENANTS))
        val port = registrationStatus.ifAvailable ?: throw ToolsDisabledException()
        return RegistrationStatusResponse.from(port.status(id))
    }

    private fun registrationPort() = registration.ifAvailable ?: throw ToolsDisabledException()

    private companion object {
        const val TENANTS = "tenants"
        const val PLATFORM_READ = "platform:Read"
        const val PLATFORM_REGISTER_TENANT = "platform:RegisterTenant"
        const val CATALOG_HEADER = "X-Telos-Catalog"
        const val CATALOG_UNAVAILABLE = "UNAVAILABLE"
    }
}
