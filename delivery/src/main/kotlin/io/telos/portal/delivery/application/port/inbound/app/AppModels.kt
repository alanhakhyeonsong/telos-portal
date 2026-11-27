package io.telos.portal.delivery.application.port.inbound.app

import io.telos.portal.delivery.domain.model.AppName
import io.telos.portal.delivery.domain.model.DeliveryScope
import io.telos.portal.delivery.domain.model.EnvironmentId
import io.telos.portal.delivery.domain.model.HealthStatus
import io.telos.portal.delivery.domain.model.SyncStatus
import io.telos.portal.delivery.domain.model.TenantId

/**
 * 앱 목록 질의. tenants 가 null 이면 모든 팀(플랫폼 역할). visible 은 그 환경의 앱을 사용자가 읽을 수 있는지(인가 판정)다.
 * after 는 앞 쪽의 마지막 (팀, 앱)이다
 */
class ListAppsQuery(
    val tenants: Set<TenantId>?,
    val visible: (DeliveryScope) -> Boolean,
    val limit: Int,
    val after: AppKey?,
) {
    init {
        require(limit in 1..MAX_LIMIT) { "limit 범위 밖이다: $limit" }
    }

    private companion object {
        const val MAX_LIMIT = 100
    }
}

data class AppKey(
    val tenant: TenantId,
    val app: AppName,
) : Comparable<AppKey> {
    override fun compareTo(other: AppKey): Int = compareValuesBy(this, other, { it.tenant.value }, { it.app.value })
}

data class AppSummaryResult(
    val key: AppKey,
    /** 보이는 환경만, 환경 이름 오름차순 */
    val environments: List<EnvironmentStateResult>,
)

data class EnvironmentStateResult(
    val environment: EnvironmentId,
    val sync: SyncStatus,
    val health: HealthStatus,
    /** 테넌트의 CI 배포 환경(DEPLOY_ENV)이면 true (롤백은 즉시 커밋, 아니면 PR) */
    val deployEnv: Boolean,
    /** GitOps 도구가 아직 한 번도 동기화하지 못했다(첫 빌드 전). 배포 기록·되돌리기 대상이 없다 */
    val awaitingFirstDeploy: Boolean,
)

data class AppPageResult(
    val items: List<AppSummaryResult>,
    val next: AppKey?,
)
