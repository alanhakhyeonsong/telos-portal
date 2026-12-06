package io.telos.portal.delivery.adapter.history.restIn

import io.telos.portal.authz.adapter.common.web.AccessGuard
import io.telos.portal.authz.adapter.common.web.ResourceNames
import io.telos.portal.common.web.CursorPage
import io.telos.portal.common.web.PageRequests
import io.telos.portal.delivery.DeliveryEnabled
import io.telos.portal.delivery.application.port.inbound.history.DeliveryHistoryInPort
import io.telos.portal.delivery.application.port.inbound.history.ListDeliveriesQuery
import io.telos.portal.delivery.application.port.inbound.rollout.GetRolloutInPort
import io.telos.portal.delivery.domain.model.AppName
import io.telos.portal.delivery.domain.model.CommitSha
import io.telos.portal.delivery.domain.model.DeliveryKey
import io.telos.portal.delivery.domain.model.DeliveryScope
import io.telos.portal.delivery.domain.model.EnvironmentId
import io.telos.portal.delivery.domain.model.TenantId
import org.springframework.beans.factory.ObjectProvider
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.security.oauth2.core.oidc.user.OidcUser
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

/**
 * 앱 상세 > 배포 추적 (design.md §3.13.5). 환경마다 deploy:Read 를 trn:telos:<env>:<team>:app/<app> 에 판정한다.
 * 다른 팀은 404, 권한이 없으면 403 이다(AccessGuard). 식별자 형식은 판정 전에 검사한다(400 INVALID_IDENTIFIER)
 */
@RestController
@RequestMapping("/api/teams/{team}/apps/{app}/environments/{environment}/deliveries")
@DeliveryEnabled
class DeliveryHistoryController(
    private val guard: AccessGuard,
    private val names: ResourceNames,
    private val history: DeliveryHistoryInPort,
    private val rollouts: ObjectProvider<GetRolloutInPort>,
) {
    /** 최근 것부터(처음 본 시각 내림차순, 같으면 내부 id 내림차순). limit 기본 20·최대 100, cursor 는 앞 쪽의 nextCursor */
    @GetMapping
    fun list(
        @AuthenticationPrincipal user: OidcUser,
        @PathVariable("team") team: String,
        @PathVariable("app") app: String,
        @PathVariable("environment") environment: String,
        @RequestParam(name = "limit", required = false) limit: Int?,
        @RequestParam(name = "cursor", required = false) cursor: String?,
    ): CursorPage<DeliveryResponse> {
        val scope = DeliveryScope(TenantId(team), AppName(app), EnvironmentId(environment))
        guard.require(user, DEPLOY_READ, trn(scope))
        val page = history.list(ListDeliveriesQuery(scope, PageRequests.limit(limit), cursor?.let(DeliveryCursorCodec::decode)))
        return CursorPage(page.items.map(DeliveryResponse::from), page.next?.let(DeliveryCursorCodec::encode))
    }

    /**
     * 커밋 하나의 기록. build(빌드 번호)를 주면 그 빌드의 기록, 없으면 그 커밋의 가장 새 빌드 기록이다(FX-D1). 없으면 404 DELIVERY_NOT_FOUND. 그 환경의 진행 중 최신 기록이면 점진 배포 상태(rollout)를 붙인다.
     * 도구 연결이 꺼져 있거나 조회에 실패하면 rollout 은 null 이다(기록은 DB 만으로 답한다)
     */
    @GetMapping("/{commitSha}")
    fun get(
        @AuthenticationPrincipal user: OidcUser,
        @PathVariable("team") team: String,
        @PathVariable("app") app: String,
        @PathVariable("environment") environment: String,
        @PathVariable("commitSha") commitSha: String,
        @RequestParam(name = "build", required = false) build: Long?,
    ): DeliveryResponse {
        val sha = CommitSha(commitSha)
        val scope = DeliveryScope(TenantId(team), AppName(app), EnvironmentId(environment))
        guard.require(user, DEPLOY_READ, trn(scope))
        val record = history.get(DeliveryKey(scope, sha, build))
        return DeliveryResponse.from(record, rollouts.ifAvailable?.forDelivery(record))
    }

    /** 앱 상세 > 배포 추적의 리소스. 환경마다 판정한다 (design.md §3.13.5) */
    private fun trn(scope: DeliveryScope): String = names.app(scope.environment.toString(), scope.tenant.toString(), scope.app.toString())

    private companion object {
        const val DEPLOY_READ = "deploy:Read"
    }
}
