package io.telos.portal.delivery.adapter.strategy.restIn

import io.telos.portal.authz.adapter.common.web.AccessGuard
import io.telos.portal.authz.adapter.common.web.ResourceNames
import io.telos.portal.common.web.TraceIds
import io.telos.portal.delivery.DeliveryEnabled
import io.telos.portal.delivery.application.port.inbound.strategy.ChangeDeliveryStrategyInPort
import io.telos.portal.delivery.application.port.inbound.strategy.ChangeStrategyCommand
import io.telos.portal.delivery.domain.exception.ToolsDisabledException
import io.telos.portal.delivery.domain.model.AppName
import io.telos.portal.delivery.domain.model.CanaryPreset
import io.telos.portal.delivery.domain.model.DeliveryStrategy
import io.telos.portal.delivery.domain.model.TenantId
import org.springframework.beans.factory.ObjectProvider
import org.springframework.http.ResponseEntity
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.security.oauth2.core.oidc.user.OidcUser
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.servlet.support.ServletUriComponentsBuilder

/**
 * 앱 설정 > 배포 전략 (계획서 핵심 로직 1, PD-D5). app:Configure 를 앱의 CI 자동 배포 환경 리소스 trn:telos:<stage>:<team>:app/<app> 에 판정한다
 * (developer 는 Alpha, release-manager 는 모든 환경). 결과는 GitOps 커밋이나 PR 이라 202 이고 Location 은 그 환경의 Rollout 상태다
 */
@RestController
@RequestMapping("/api/teams/{team}/apps/{app}/strategy")
@DeliveryEnabled
class StrategyController(
    private val guard: AccessGuard,
    private val names: ResourceNames,
    private val strategy: ObjectProvider<ChangeDeliveryStrategyInPort>,
) {
    @PutMapping
    fun change(
        @AuthenticationPrincipal user: OidcUser,
        @PathVariable("team") team: String,
        @PathVariable("app") app: String,
        @RequestBody body: StrategyRequest,
    ): ResponseEntity<StrategyChangeResponse> {
        val tenant = TenantId(team)
        val appName = AppName(app)
        val requested = DeliveryStrategy.parse(body.strategy)
        val preset = CanaryPreset.parse(body.preset)
        val port = strategy.ifAvailable ?: throw ToolsDisabledException()
        val environment = port.configureEnvironment(tenant, appName)
        guard.require(user, APP_CONFIGURE, names.app(environment.toString(), tenant.toString(), appName.toString()))
        val requestId = TraceIds.current() ?: TraceIds.newId()
        val command =
            ChangeStrategyCommand(tenant, appName, requested, preset, body.manualGate ?: true, guard.principal(user).username, requestId)
        val result = port.change(command)
        val location =
            ServletUriComponentsBuilder
                .fromCurrentContextPath()
                .path("/api/teams/{team}/apps/{app}/environments/{env}/rollout")
                .buildAndExpand(tenant.value, appName.value, environment.value)
                .toUri()
        return ResponseEntity.accepted().location(location).body(StrategyChangeResponse.from(result))
    }

    private companion object {
        const val APP_CONFIGURE = "app:Configure"
    }
}
