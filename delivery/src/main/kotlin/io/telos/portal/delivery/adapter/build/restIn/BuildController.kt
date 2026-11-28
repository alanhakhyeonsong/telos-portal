package io.telos.portal.delivery.adapter.build.restIn

import io.telos.portal.authz.adapter.common.web.AccessGuard
import io.telos.portal.authz.adapter.common.web.ResourceNames
import io.telos.portal.common.web.CursorPage
import io.telos.portal.common.web.PageRequests
import io.telos.portal.delivery.DeliveryEnabled
import io.telos.portal.delivery.application.port.inbound.app.AppKey
import io.telos.portal.delivery.application.port.inbound.build.BuildInPort
import io.telos.portal.delivery.application.port.inbound.build.BuildSourceInPort
import io.telos.portal.delivery.domain.exception.InvalidIdentifierException
import io.telos.portal.delivery.domain.exception.ToolsDisabledException
import io.telos.portal.delivery.domain.model.AppName
import io.telos.portal.delivery.domain.model.TenantId
import org.springframework.beans.factory.ObjectProvider
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.security.oauth2.core.oidc.user.OidcUser
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter
import org.springframework.web.servlet.support.ServletUriComponentsBuilder

/**
 * 앱 상세 > 빌드 (design.md §3.13.5). 리소스는 trn:telos:mgmt:<team>:app/<app> 이다(빌드는 Management 에서 돈다).
 * 조회 build:Read, 실행 build:Run, 중단 build:Cancel. 실행은 비동기 접수라 202 + 큐 상태 주소다(ADR 0023).
 * 도구 연결(주기 조회 설정)이 꺼져 있으면 503 TOOLS_DISABLED
 */
@RestController
@RequestMapping("/api/teams/{team}/apps/{app}/builds")
@DeliveryEnabled
class BuildController(
    private val guard: AccessGuard,
    private val names: ResourceNames,
    private val builds: ObjectProvider<BuildInPort>,
    private val sources: ObjectProvider<BuildSourceInPort>,
    private val streamer: BuildLogStreamer,
) {
    /** 배포 브랜치의 최근 빌드, 최신 것부터. Jenkins 가 남긴 범위(최근 30개)뿐이라 다음 쪽이 없다(nextCursor 는 늘 null) */
    @GetMapping
    fun list(
        @AuthenticationPrincipal user: OidcUser,
        @PathVariable("team") team: String,
        @PathVariable("app") app: String,
        @RequestParam(name = "limit", required = false) limit: Int?,
    ): CursorPage<BuildResponse> {
        val key = authorized(user, team, app, BUILD_READ)
        return CursorPage(port().recent(key, PageRequests.limit(limit)).map(BuildResponse::from), null)
    }

    /**
     * 빌드 출처. 자기 Job 이 없고 같은 팀 다른 앱의 빌드가 이미지를 함께 게시하는 앱이면 ownJob=false 와 게시한 앱을 준다.
     * 화면은 이것으로 빌드 실행을 막고 게시한 앱의 빌드로 안내한다
     */
    @GetMapping("/source")
    fun source(
        @AuthenticationPrincipal user: OidcUser,
        @PathVariable("team") team: String,
        @PathVariable("app") app: String,
    ): BuildSourceResponse {
        val key = authorized(user, team, app, BUILD_READ)
        val port = sources.ifAvailable ?: throw ToolsDisabledException()
        return BuildSourceResponse.from(port.source(key))
    }

    @PostMapping
    fun run(
        @AuthenticationPrincipal user: OidcUser,
        @PathVariable("team") team: String,
        @PathVariable("app") app: String,
    ): ResponseEntity<BuildQueuedResponse> {
        val key = authorized(user, team, app, BUILD_RUN)
        val queueId = port().run(key)
        val location =
            ServletUriComponentsBuilder
                .fromCurrentRequestUri()
                .path("/queue/{id}")
                .buildAndExpand(queueId)
                .toUri()
        return ResponseEntity.accepted().location(location).body(BuildQueuedResponse(queueId))
    }

    @GetMapping("/queue/{queueId}")
    fun queue(
        @AuthenticationPrincipal user: OidcUser,
        @PathVariable("team") team: String,
        @PathVariable("app") app: String,
        @PathVariable("queueId") queueId: Long,
    ): QueueStatusResponse {
        val key = authorized(user, team, app, BUILD_READ)
        return QueueStatusResponse.from(port().queue(key, positive(queueId)))
    }

    /** 중단은 요청만 받는다(빌드가 끝나기까지 시간이 걸린다). 끝난 빌드도 202 다 */
    @PostMapping("/{number}/stop")
    fun stop(
        @AuthenticationPrincipal user: OidcUser,
        @PathVariable("team") team: String,
        @PathVariable("app") app: String,
        @PathVariable("number") number: Long,
    ): ResponseEntity<Void> {
        val key = authorized(user, team, app, BUILD_CANCEL)
        port().cancel(key, positive(number))
        return ResponseEntity.accepted().build()
    }

    /** 로그 SSE. 다시 연결할 때는 Last-Event-ID(받은 마지막 위치)부터 이어 준다. 상한은 BuildLogStreamer */
    @GetMapping("/{number}/log", produces = [MediaType.TEXT_EVENT_STREAM_VALUE])
    fun log(
        @AuthenticationPrincipal user: OidcUser,
        @PathVariable("team") team: String,
        @PathVariable("app") app: String,
        @PathVariable("number") number: Long,
        @RequestHeader(name = "Last-Event-ID", required = false) lastEventId: String?,
    ): SseEmitter {
        val key = authorized(user, team, app, BUILD_READ)
        val start = lastEventId?.toLongOrNull()?.takeIf { it >= 0 } ?: 0
        return streamer.stream(port(), key, positive(number), start)
    }

    private fun authorized(
        user: OidcUser,
        team: String,
        app: String,
        action: String,
    ): AppKey {
        val key = AppKey(TenantId(team), AppName(app))
        guard.require(user, action, names.managementApp(key.tenant.toString(), key.app.toString()))
        return key
    }

    private fun port(): BuildInPort = builds.ifAvailable ?: throw ToolsDisabledException()

    private fun positive(n: Long): Long = n.takeIf { it > 0 } ?: throw InvalidIdentifierException("번호 형식이 아닙니다")

    private companion object {
        const val BUILD_READ = "build:Read"
        const val BUILD_RUN = "build:Run"
        const val BUILD_CANCEL = "build:Cancel"
    }
}
