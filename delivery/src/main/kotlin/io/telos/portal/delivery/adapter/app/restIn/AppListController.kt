package io.telos.portal.delivery.adapter.app.restIn

import io.telos.portal.authz.adapter.common.web.AccessGuard
import io.telos.portal.authz.adapter.common.web.ResourceNames
import io.telos.portal.common.web.CursorPage
import io.telos.portal.common.web.Cursors
import io.telos.portal.common.web.InvalidPageRequestException
import io.telos.portal.common.web.PageRequests
import io.telos.portal.delivery.DeliveryEnabled
import io.telos.portal.delivery.application.port.inbound.app.AppKey
import io.telos.portal.delivery.application.port.inbound.app.ListAppsInPort
import io.telos.portal.delivery.application.port.inbound.app.ListAppsQuery
import io.telos.portal.delivery.domain.exception.InvalidIdentifierException
import io.telos.portal.delivery.domain.exception.ToolsDisabledException
import io.telos.portal.delivery.domain.model.AppName
import io.telos.portal.delivery.domain.model.TenantId
import org.springframework.beans.factory.ObjectProvider
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.security.oauth2.core.oidc.user.OidcUser
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

/**
 * 앱 목록 (화면 "앱 목록", design.md §3.13.5). 범위는 사용자 팀이고, 플랫폼 역할이 있으면 모든 팀이다.
 * 앱마다 환경별로 deploy:Read 를 trn:telos:<env>:<team>:app/<app> 에 판정해 보이는 환경만 담는다(판정은 감사 기록에 남는다).
 * 도구 연결(주기 조회 설정)이 꺼져 있으면 503 TOOLS_DISABLED
 */
@RestController
@RequestMapping("/api/apps")
@DeliveryEnabled
class AppListController(
    private val guard: AccessGuard,
    private val names: ResourceNames,
    private val apps: ObjectProvider<ListAppsInPort>,
) {
    /** 팀·앱 이름 오름차순. limit 기본 20·최대 100, cursor 는 앞 쪽의 nextCursor */
    @GetMapping
    fun list(
        @AuthenticationPrincipal user: OidcUser,
        @RequestParam(name = "limit", required = false) limit: Int?,
        @RequestParam(name = "cursor", required = false) cursor: String?,
    ): CursorPage<AppResponse> {
        val port = apps.ifAvailable ?: throw ToolsDisabledException()
        val principal = guard.principal(user)
        val query =
            ListAppsQuery(
                tenants = if (principal.platformRoles.isEmpty()) principal.teams.map { TenantId(it.value) }.toSet() else null,
                // 대응표에 없는 환경은 TRN 을 만들 수 없어 보이지 않는다 (ADR 0031)
                visible = { s ->
                    val resource = names.appOrNull(s.environment.toString(), s.tenant.toString(), s.app.toString())
                    resource != null && guard.allowed(principal, DEPLOY_READ, resource)
                },
                limit = PageRequests.limit(limit),
                after = cursor?.let(::decode),
            )
        val page = port.list(query)
        return CursorPage(page.items.map(AppResponse::from), page.next?.let { Cursors.encode(listOf(it.tenant.value, it.app.value)) })
    }

    private fun decode(raw: String): AppKey {
        val (tenant, app) = Cursors.decode(raw, CURSOR_PARTS)
        return try {
            AppKey(TenantId(tenant), AppName(app))
        } catch (_: InvalidIdentifierException) {
            throw InvalidPageRequestException(Cursors.INVALID)
        }
    }

    private companion object {
        const val DEPLOY_READ = "deploy:Read"
        const val CURSOR_PARTS = 2
    }
}
