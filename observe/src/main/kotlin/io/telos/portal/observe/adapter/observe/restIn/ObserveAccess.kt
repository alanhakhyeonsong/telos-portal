package io.telos.portal.observe.adapter.observe.restIn

import io.telos.portal.authz.AuthzPolicyEnabled
import io.telos.portal.authz.adapter.common.web.AccessGuard
import io.telos.portal.authz.adapter.common.web.ResourceNames
import io.telos.portal.observe.ObserveEnabled
import io.telos.portal.observe.domain.model.AppName
import io.telos.portal.observe.domain.model.EnvironmentId
import io.telos.portal.observe.domain.model.ObserveScope
import io.telos.portal.observe.domain.model.TenantId
import org.springframework.security.oauth2.core.oidc.user.OidcUser
import org.springframework.stereotype.Component

/**
 * 관측 API 의 범위 검사와 인가. 경로 변수를 VO 로 검사한 뒤 그 값으로 TRN(trn:telos:<논리 환경>:<team>:app/<app>)을 만들어
 * AccessGuard 로 판정한다(다른 팀 404, 권한 없음 403, 대응표에 없는 환경 404). 컨트롤러가 도메인 모델을 반환하지 않게 따로 둔다
 */
@Component
@AuthzPolicyEnabled
@ObserveEnabled
class ObserveAccess(
    private val guard: AccessGuard,
    private val names: ResourceNames,
) {
    fun scope(
        user: OidcUser,
        team: String,
        app: String,
        environment: String,
        action: String,
    ): ObserveScope {
        val scope = ObserveScope(TenantId(team), AppName(app), EnvironmentId(environment))
        require(user, action, scope)
        return scope
    }

    fun require(
        user: OidcUser,
        action: String,
        scope: ObserveScope,
    ) {
        guard.require(user, action, names.app(scope.environment.value, scope.tenant.value, scope.app.value))
    }
}
