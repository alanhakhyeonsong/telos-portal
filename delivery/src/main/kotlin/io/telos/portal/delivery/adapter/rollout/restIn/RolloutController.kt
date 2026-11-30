package io.telos.portal.delivery.adapter.rollout.restIn

import io.telos.portal.authz.adapter.common.web.AccessGuard
import io.telos.portal.authz.adapter.common.web.ResourceNames
import io.telos.portal.common.web.TraceIds
import io.telos.portal.delivery.DeliveryEnabled
import io.telos.portal.delivery.application.port.inbound.rollout.GetRolloutInPort
import io.telos.portal.delivery.application.port.inbound.rollout.RolloutActionCommand
import io.telos.portal.delivery.application.port.inbound.rollout.RolloutActionInPort
import io.telos.portal.delivery.domain.exception.ToolsDisabledException
import io.telos.portal.delivery.domain.model.AppName
import io.telos.portal.delivery.domain.model.DeliveryScope
import io.telos.portal.delivery.domain.model.EnvironmentId
import io.telos.portal.delivery.domain.model.RolloutAction
import io.telos.portal.delivery.domain.model.TenantId
import org.springframework.beans.factory.ObjectProvider
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.security.oauth2.core.oidc.user.OidcUser
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

/**
 * 배포 기록의 점진 배포 패널 (ADR 0035, design.md §4.5·§3.13.4). 리소스는 롤백과 같은 trn:telos:<env>:<team>:app/<app> 이다.
 * 조회는 deploy:Read, 다음 단계·끝까지·전환은 deploy:Advance, 중단은 deploy:Abort.
 * 동작은 포털 액션 계정으로 Argo CD resource action 을 부른다(트래픽만 옮기고 Git 은 바꾸지 않는다, CLAUDE.md §1 예외)
 */
@RestController
@RequestMapping("/api/teams/{team}/apps/{app}/environments/{environment}/rollout")
@DeliveryEnabled
class RolloutController(
    private val guard: AccessGuard,
    private val names: ResourceNames,
    private val rollouts: ObjectProvider<GetRolloutInPort>,
    private val actions: ObjectProvider<RolloutActionInPort>,
) {
    /** Rollout 이 없으면 strategy ROLLING. Application 이 없으면 404 APP_NOT_FOUND */
    @GetMapping
    fun get(
        @AuthenticationPrincipal user: OidcUser,
        @PathVariable("team") team: String,
        @PathVariable("app") app: String,
        @PathVariable("environment") environment: String,
    ): RolloutResponse {
        val scope = DeliveryScope(TenantId(team), AppName(app), EnvironmentId(environment))
        guard.require(user, DEPLOY_READ, trn(scope))
        val port = rollouts.ifAvailable ?: throw ToolsDisabledException()
        val result = port.rollout(scope)
        return RolloutResponse.from(result.view, result.strategySwitch)
    }

    /** 지금 상태에서 할 수 없으면 409 ROLLOUT_STATE_CONFLICT, 액션 계정이 없으면 503 TOOLS_DISABLED */
    @PostMapping("/actions")
    fun act(
        @AuthenticationPrincipal user: OidcUser,
        @PathVariable("team") team: String,
        @PathVariable("app") app: String,
        @PathVariable("environment") environment: String,
        @RequestBody body: RolloutActionRequest,
    ): RolloutActionResponse {
        val scope = DeliveryScope(TenantId(team), AppName(app), EnvironmentId(environment))
        val action = RolloutAction.parse(body.action)
        guard.require(user, if (action == RolloutAction.ABORT) DEPLOY_ABORT else DEPLOY_ADVANCE, trn(scope))
        val port = actions.ifAvailable ?: throw ToolsDisabledException()
        val requestId = TraceIds.current() ?: TraceIds.newId()
        return RolloutActionResponse.from(port.act(RolloutActionCommand(scope, action, guard.principal(user).username, requestId)))
    }

    private fun trn(scope: DeliveryScope): String = names.app(scope.environment.toString(), scope.tenant.toString(), scope.app.toString())

    private companion object {
        const val DEPLOY_READ = "deploy:Read"
        const val DEPLOY_ADVANCE = "deploy:Advance"
        const val DEPLOY_ABORT = "deploy:Abort"
    }
}
