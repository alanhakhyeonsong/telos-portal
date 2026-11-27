package io.telos.portal.observe.adapter.observe.restIn

import io.telos.portal.authz.AuthzPolicyEnabled
import io.telos.portal.authz.adapter.common.web.AccessGuard
import io.telos.portal.authz.adapter.common.web.ResourceNames
import io.telos.portal.common.web.CursorPage
import io.telos.portal.common.web.PageRequests
import io.telos.portal.observe.ObserveEnabled
import io.telos.portal.observe.application.port.inbound.alert.AlertQueryInPort
import io.telos.portal.observe.application.port.inbound.alert.PlatformAlertQuery
import io.telos.portal.observe.domain.model.EnvironmentId
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.security.oauth2.core.oidc.user.OidcUser
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

/**
 * 운영 > 플랫폼 알림 (앱 네임스페이스가 아닌 알림, 계획 portal-observe-mgmt-delivery C-9). platform:Read 를
 * trn:telos:mgmt:*:platform/alerts 에 판정한다. 최신 startsAt 순, 커서
 */
@RestController
@RequestMapping("/api/platform/alerts")
@AuthzPolicyEnabled
@ObserveEnabled
class PlatformAlertController(
    private val guard: AccessGuard,
    private val names: ResourceNames,
    private val alerts: AlertQueryInPort,
) {
    @GetMapping
    fun list(
        @AuthenticationPrincipal user: OidcUser,
        @RequestParam(name = "cluster", required = false) cluster: String?,
        @RequestParam(name = "state", required = false) state: String?,
        @RequestParam(name = "limit", required = false) limit: Int?,
        @RequestParam(name = "cursor", required = false) cursor: String?,
    ): CursorPage<AlertResponse> {
        guard.require(user, PLATFORM_READ, names.platform(RESOURCE))
        val query =
            PlatformAlertQuery(
                cluster?.let { EnvironmentId(it).value },
                AlertCursors.status(state),
                PageRequests.limit(limit),
                AlertCursors.decode(cursor),
            )
        val page = alerts.platformAlerts(query)
        return CursorPage(page.items.map(AlertResponse::from), page.next?.let(AlertCursors::encode))
    }

    private companion object {
        const val PLATFORM_READ = "platform:Read"
        const val RESOURCE = "alerts"
    }
}
