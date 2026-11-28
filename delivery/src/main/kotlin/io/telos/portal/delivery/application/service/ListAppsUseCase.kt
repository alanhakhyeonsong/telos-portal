package io.telos.portal.delivery.application.service

import io.telos.portal.delivery.DeliveryPollEnabled
import io.telos.portal.delivery.application.port.inbound.app.AppKey
import io.telos.portal.delivery.application.port.inbound.app.AppPageResult
import io.telos.portal.delivery.application.port.inbound.app.AppSummaryResult
import io.telos.portal.delivery.application.port.inbound.app.EnvironmentStateResult
import io.telos.portal.delivery.application.port.inbound.app.ListAppsInPort
import io.telos.portal.delivery.application.port.inbound.app.ListAppsQuery
import io.telos.portal.delivery.application.port.outbound.cd.SyncStateOutPort
import io.telos.portal.delivery.application.service.support.DeployEnvPolicy
import io.telos.portal.delivery.application.service.support.ToolCalls
import org.springframework.stereotype.Service

/**
 * 앱 목록. 원본은 GitOps 도구의 테넌트 앱이다: ApplicationSet 이 테넌트 저장소 apps/<app>/app.yaml 의 환경마다 Application 을 만든다
 * (design.md §3.5.1). 그래서 테넌트 저장소를 따로 읽지 않는다. 앱 수가 적어 전부 읽고 거른 뒤 쪽을 나눈다
 */
@Service
@DeliveryPollEnabled
class ListAppsUseCase(
    private val syncStates: SyncStateOutPort,
    private val deployEnvPolicy: DeployEnvPolicy,
) : ListAppsInPort {
    override fun list(query: ListAppsQuery): AppPageResult {
        val apps =
            ToolCalls
                .call(ToolCalls.GITOPS_CD) { syncStates.applications() }
                .filter { query.tenants == null || it.scope.tenant in query.tenants }
                .groupBy { AppKey(it.scope.tenant, it.scope.app) }
                .filterKeys { query.after == null || it > query.after }
                .toSortedMap()
                .asSequence()
                .mapNotNull { (key, states) ->
                    // 판정(감사 기록)은 환경마다 한 번이다. 다음 쪽 판정에 필요한 하나까지만 본다
                    states
                        .filter { query.visible(it.scope) }
                        .sortedBy { it.scope.environment.value }
                        .map {
                            EnvironmentStateResult(
                                it.scope.environment,
                                it.sync,
                                it.health,
                                deployEnvPolicy.deployEnv(it),
                                awaitingFirstDeploy = it.revision == null,
                            )
                        }.takeIf { it.isNotEmpty() }
                        ?.let { AppSummaryResult(key, it) }
                }.take(query.limit + 1)
                .toList()
        val items = apps.take(query.limit)
        return AppPageResult(items, if (apps.size > query.limit) items.last().key else null)
    }
}
