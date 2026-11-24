package io.telos.portal.delivery.adapter.image.restIn

import io.telos.portal.authz.adapter.common.web.AccessGuard
import io.telos.portal.common.web.CursorPage
import io.telos.portal.common.web.Cursors
import io.telos.portal.common.web.InvalidPageRequestException
import io.telos.portal.common.web.PageRequests
import io.telos.portal.delivery.DeliveryEnabled
import io.telos.portal.delivery.application.port.inbound.app.AppKey
import io.telos.portal.delivery.application.port.inbound.image.ImageInPort
import io.telos.portal.delivery.domain.exception.ToolsDisabledException
import io.telos.portal.delivery.domain.model.AppName
import io.telos.portal.delivery.domain.model.TenantId
import org.springframework.beans.factory.ObjectProvider
import org.springframework.beans.factory.annotation.Value
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.security.oauth2.core.oidc.user.OidcUser
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

/**
 * 앱 상세 > 이미지 (design.md §3.13.5). image:Read 를 trn:telos:<Management CLUSTER_ID>:<team>:app/<app> 에 판정한다.
 * 레지스트리 robot 은 모든 팀 프로젝트를 읽을 수 있어(2026-11-24 실측) 팀 범위는 이 판정이 막는다
 */
@RestController
@RequestMapping("/api/teams/{team}/apps/{app}/images")
@DeliveryEnabled
class ImageController(
    private val guard: AccessGuard,
    private val images: ObjectProvider<ImageInPort>,
    @param:Value("\${telos.portal.delivery.management-cluster:mgmt}") private val managementCluster: String,
) {
    /** push 시각 내림차순. 커서는 레지스트리 쪽 번호와 쪽 크기를 담는다(쪽 크기가 바뀌어도 위치가 밀리지 않게) */
    @GetMapping
    fun list(
        @AuthenticationPrincipal user: OidcUser,
        @PathVariable("team") team: String,
        @PathVariable("app") app: String,
        @RequestParam(name = "limit", required = false) limit: Int?,
        @RequestParam(name = "cursor", required = false) cursor: String?,
    ): CursorPage<ImageResponse> {
        val key = AppKey(TenantId(team), AppName(app))
        guard.require(user, IMAGE_READ, "trn:telos:$managementCluster:${key.tenant}:app/${key.app}")
        val port = images.ifAvailable ?: throw ToolsDisabledException()
        val (page, size) = cursor?.let(::decode) ?: (1 to PageRequests.limit(limit))
        val result = port.list(key, size, page)
        return CursorPage(
            result.items.map(ImageResponse::from),
            result.nextPage?.let { Cursors.encode(listOf(it.toString(), size.toString())) },
        )
    }

    private fun decode(raw: String): Pair<Int, Int> {
        val (page, size) = Cursors.decode(raw, CURSOR_PARTS)
        val p = page.toIntOrNull()?.takeIf { it >= 1 } ?: throw InvalidPageRequestException(Cursors.INVALID)
        val s = size.toIntOrNull()?.takeIf { it in 1..PageRequests.MAX_LIMIT } ?: throw InvalidPageRequestException(Cursors.INVALID)
        return p to s
    }

    private companion object {
        const val IMAGE_READ = "image:Read"
        const val CURSOR_PARTS = 2
    }
}
