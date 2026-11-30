package io.telos.portal.delivery.adapter.cd.argocdOut

import io.telos.portal.delivery.DeliveryPollEnabled
import io.telos.portal.delivery.adapter.common.config.DeliveryToolClients
import io.telos.portal.delivery.application.port.outbound.cd.AppRefreshOutPort
import io.telos.portal.delivery.domain.model.DeliveryScope
import org.springframework.stereotype.Component

/**
 * Argo CD Application hard refresh (GET /api/v1/applications/{name}?refresh=hard, 조회 계정 applications get 으로 충분하다).
 * 이름은 라벨 선택자 조회 결과에서만 얻는다(사용자 입력을 경로에 넣지 않는다)
 */
@Component
@DeliveryPollEnabled
class ArgoCdAppRefreshAdapter(
    private val tools: DeliveryToolClients,
) : AppRefreshOutPort {
    override fun hardRefresh(scope: DeliveryScope): Boolean {
        val app =
            tools.argoCd
                .applications("$TENANT_LABEL=${scope.tenant},$APP_LABEL=${scope.app},$CLUSTER_LABEL=${scope.environment}")
                .firstOrNull() ?: return false
        return tools.argoCd.refresh(app.name, hard = true)
    }

    private companion object {
        const val TENANT_LABEL = "telos.io/tenant"
        const val APP_LABEL = "telos.io/app"
        const val CLUSTER_LABEL = "telos.io/cluster-id"
    }
}
