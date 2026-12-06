package io.telos.portal.delivery.adapter.rollback.restIn

import io.telos.portal.authz.adapter.common.web.AccessGuard
import io.telos.portal.authz.adapter.common.web.ResourceNames
import io.telos.portal.common.web.TraceIds
import io.telos.portal.delivery.DeliveryEnabled
import io.telos.portal.delivery.application.port.inbound.rollback.RollbackCommand
import io.telos.portal.delivery.application.port.inbound.rollback.RollbackInPort
import io.telos.portal.delivery.domain.exception.InvalidIdentifierException
import io.telos.portal.delivery.domain.exception.ToolsDisabledException
import io.telos.portal.delivery.domain.model.AppName
import io.telos.portal.delivery.domain.model.CommitSha
import io.telos.portal.delivery.domain.model.DeliveryScope
import io.telos.portal.delivery.domain.model.EnvironmentId
import io.telos.portal.delivery.domain.model.TenantId
import org.springframework.beans.factory.ObjectProvider
import org.springframework.http.ResponseEntity
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.security.oauth2.core.oidc.user.OidcUser
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.servlet.support.ServletUriComponentsBuilder

/**
 * 롤백 (design.md §3.13.5 앱 상세 > 배포 추적의 롤백 버튼). deploy:Rollback 을 trn:telos:<env>:<team>:app/<app> 에 판정한다
 * (developer 는 Alpha·Beta, Prod 는 release-manager 이상). 결과는 GitOps 커밋이나 PR 이라 202 이고 Location 은 대상 배포 기록이다
 */
@RestController
@RequestMapping("/api/teams/{team}/apps/{app}/environments/{environment}/rollback")
@DeliveryEnabled
class RollbackController(
    private val guard: AccessGuard,
    private val names: ResourceNames,
    private val rollback: ObjectProvider<RollbackInPort>,
) {
    @PostMapping
    fun rollback(
        @AuthenticationPrincipal user: OidcUser,
        @PathVariable("team") team: String,
        @PathVariable("app") app: String,
        @PathVariable("environment") environment: String,
        @RequestBody(required = false) body: RollbackRequest?,
    ): ResponseEntity<RollbackResponse> {
        val scope = DeliveryScope(TenantId(team), AppName(app), EnvironmentId(environment))
        val target = body?.targetCommitSha?.let(::CommitSha)
        val build = body?.targetBuildNumber
        if (build != null && (target == null || build < 1)) {
            throw InvalidIdentifierException("빌드 번호는 대상 커밋과 함께 1 이상으로 지정합니다")
        }
        guard.require(user, DEPLOY_ROLLBACK, names.app(scope.environment.toString(), scope.tenant.toString(), scope.app.toString()))
        val port = rollback.ifAvailable ?: throw ToolsDisabledException()
        val requestId = TraceIds.current() ?: TraceIds.newId()
        val result = port.rollback(RollbackCommand(scope, target, guard.principal(user).username, requestId, build))
        val location =
            ServletUriComponentsBuilder
                .fromCurrentContextPath()
                .path("/api/teams/{team}/apps/{app}/environments/{env}/deliveries/{sha}")
                .apply { result.targetBuildNumber?.let { queryParam("build", it) } }
                .buildAndExpand(scope.tenant.value, scope.app.value, scope.environment.value, result.target.value)
                .toUri()
        return ResponseEntity.accepted().location(location).body(RollbackResponse.from(result))
    }

    private companion object {
        const val DEPLOY_ROLLBACK = "deploy:Rollback"
    }
}
