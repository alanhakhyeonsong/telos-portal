package io.telos.portal.delivery.application.service

import io.telos.portal.common.http.ToolApiException
import io.telos.portal.delivery.DeliveryPollEnabled
import io.telos.portal.delivery.application.port.inbound.platform.ListTenantsInPort
import io.telos.portal.delivery.application.port.inbound.platform.TenantOverview
import io.telos.portal.delivery.application.port.outbound.cd.SyncStateOutPort
import io.telos.portal.delivery.application.port.outbound.cd.TenantProjectOutPort
import io.telos.portal.delivery.domain.exception.ToolApiFailedException
import org.springframework.stereotype.Service

/** 운영 > 테넌트 목록 (5-5 P5g). 테넌트 프로젝트와 테넌트 앱을 한 번씩 읽어 합친다 */
@Service
@DeliveryPollEnabled
class ListTenantsUseCase(
    private val projects: TenantProjectOutPort,
    private val syncStates: SyncStateOutPort,
) : ListTenantsInPort {
    override fun tenants(): List<TenantOverview> {
        val all = tool { projects.projects() }
        val appsByTenant =
            tool { syncStates.applications() }
                .groupBy({ it.scope.tenant }, { it.scope.app })
                .mapValues { (_, apps) -> apps.distinct().size }
        return all.map { (tenant, p) -> TenantOverview(tenant, p.gitopsRepository, p.environments, appsByTenant[tenant] ?: 0) }
    }

    private fun <T> tool(call: () -> T): T =
        try {
            call()
        } catch (e: ToolApiException) {
            throw ToolApiFailedException(ROLE, e.status)
        }

    private companion object {
        const val ROLE = "gitops-cd"
    }
}
