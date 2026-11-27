package io.telos.portal.delivery.adapter.cd.argocdOut

import io.telos.portal.delivery.DeliveryPollEnabled
import io.telos.portal.delivery.adapter.common.config.DeliveryToolClients
import io.telos.portal.delivery.application.port.outbound.cd.BuildAreaOutPort
import io.telos.portal.delivery.application.port.outbound.cd.BuildAreaState
import io.telos.portal.delivery.domain.model.TenantId
import org.springframework.stereotype.Component

/**
 * 팀 빌드 영역 = Argo CD Application build-<id> (ApplicationSet build-namespaces, 프로젝트 platform-mgmt).
 * 포털 조회 역할은 applications get 을 모든 프로젝트에 가져 읽을 수 있다(telos-gitops clusters/mgmt/argocd values). 없거나 권한 밖이면 MISSING.
 * build-<id> 를 실제 클러스터에서 읽은 적은 없다(라이브 미검증, 2026-11-28)
 */
@Component
@DeliveryPollEnabled
class ArgoCdBuildAreaAdapter(
    private val tools: DeliveryToolClients,
) : BuildAreaOutPort {
    override fun buildArea(tenant: TenantId): BuildAreaState {
        val app = tools.argoCd.application("$PREFIX$tenant") ?: return BuildAreaState.MISSING
        return if (app.syncStatus == SYNCED && app.healthStatus == HEALTHY) BuildAreaState.READY else BuildAreaState.PROGRESSING
    }

    private companion object {
        const val PREFIX = "build-"
        const val SYNCED = "Synced"
        const val HEALTHY = "Healthy"
    }
}
