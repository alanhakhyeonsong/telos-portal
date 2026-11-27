package io.telos.portal.delivery.adapter.cd.argocdOut

import io.telos.portal.common.argocd.ArgoApplication
import io.telos.portal.delivery.DeliveryPollEnabled
import io.telos.portal.delivery.adapter.common.config.DeliveryToolClients
import io.telos.portal.delivery.application.port.outbound.cd.AppSyncState
import io.telos.portal.delivery.application.port.outbound.cd.SyncStateOutPort
import io.telos.portal.delivery.domain.exception.InvalidIdentifierException
import io.telos.portal.delivery.domain.model.AppName
import io.telos.portal.delivery.domain.model.CommitSha
import io.telos.portal.delivery.domain.model.DeliveryScope
import io.telos.portal.delivery.domain.model.EnvironmentId
import io.telos.portal.delivery.domain.model.GitRepository
import io.telos.portal.delivery.domain.model.HealthStatus
import io.telos.portal.delivery.domain.model.SyncStatus
import io.telos.portal.delivery.domain.model.TenantId
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component
import java.time.Clock

/**
 * Argo CD Application → 앱 동기화 상태 (2026-11-24 실측). 대상은 프로비저너가 만든 테넌트 앱(라벨 telos.io/tenant, app, cluster-id)이다.
 * 값 파일 저장소는 ref=values 소스이고, 그 리비전은 같은 자리의 status.sync.revisions 다.
 * 그 자리에 리비전이 없으면(첫 빌드 전이라 values-image 가 없어 한 번도 비교·동기화하지 못함, 2026-11-28 실측) 배포 전 상태로 포함한다(revision null).
 * 동기화 작업이 Failed·Error 로 끝났으면 실패로 본다. 라벨 telos.io/deploy-env("true"·"false")는 자동 배포 환경 표시다(없거나 다른 값이면 null)
 */
@Component
@DeliveryPollEnabled
class ArgoCdSyncStateAdapter(
    private val tools: DeliveryToolClients,
    private val clock: Clock = Clock.systemUTC(),
) : SyncStateOutPort {
    override fun applications(): List<AppSyncState> = tools.argoCd.applications(TENANT_LABEL).mapNotNull(::safeState)

    override fun application(name: String): AppSyncState? = tools.argoCd.application(name)?.let(::safeState)

    override fun application(scope: DeliveryScope): AppSyncState? {
        val selector = "$TENANT_LABEL=${scope.tenant},$APP_LABEL=${scope.app},$CLUSTER_LABEL=${scope.environment}"
        return tools.argoCd.applications(selector).firstNotNullOfOrNull(::safeState)
    }

    override fun applications(
        tenant: TenantId,
        app: AppName,
    ): List<AppSyncState> = tools.argoCd.applications("$TENANT_LABEL=$tenant,$APP_LABEL=$app").mapNotNull(::safeState)

    private fun safeState(a: ArgoApplication): AppSyncState? =
        try {
            toState(a)
        } catch (e: InvalidIdentifierException) {
            log.warn("Application 값 형식 오류로 건너뜀 name={} message={}", a.name, e.message)
            null
        }

    private fun toState(a: ArgoApplication): AppSyncState? {
        val tenant = a.labels[TENANT_LABEL] ?: return null
        val app = a.labels[APP_LABEL] ?: return null
        val env = a.labels[CLUSTER_LABEL] ?: return null
        val index = a.sources.indexOfFirst { it.ref == VALUES_REF }
        if (index < 0) return null
        val repository = repository(a.sources[index].repoUrl) ?: return null
        return AppSyncState(
            scope = DeliveryScope(TenantId(tenant), AppName(app), EnvironmentId(env)),
            repository = repository,
            revision =
                a.syncRevisions
                    .getOrNull(index)
                    ?.takeIf { it.isNotBlank() }
                    ?.let(::CommitSha),
            sync =
                when (a.syncStatus) {
                    "Synced" -> SyncStatus.SYNCED
                    "OutOfSync" -> SyncStatus.OUT_OF_SYNC
                    else -> SyncStatus.UNKNOWN
                },
            health = HEALTH[a.healthStatus] ?: HealthStatus.UNKNOWN,
            operationFailed = a.operationPhase in FAILED_PHASES,
            observedAt = a.reconciledAt ?: clock.instant(),
            deployEnv = a.labels[DEPLOY_ENV_LABEL]?.toBooleanStrictOrNull(),
        )
    }

    private fun repository(url: String): GitRepository? {
        val m = GITHUB_URL.matchEntire(url) ?: return null
        return GitRepository(m.groupValues[1], m.groupValues[2])
    }

    private companion object {
        val log = LoggerFactory.getLogger(ArgoCdSyncStateAdapter::class.java)
        const val TENANT_LABEL = "telos.io/tenant"
        const val APP_LABEL = "telos.io/app"
        const val CLUSTER_LABEL = "telos.io/cluster-id"
        const val DEPLOY_ENV_LABEL = "telos.io/deploy-env"
        const val VALUES_REF = "values"
        val FAILED_PHASES = setOf("Failed", "Error")
        val HEALTH =
            mapOf(
                "Healthy" to HealthStatus.HEALTHY,
                "Progressing" to HealthStatus.PROGRESSING,
                "Degraded" to HealthStatus.DEGRADED,
                "Suspended" to HealthStatus.SUSPENDED,
                "Missing" to HealthStatus.MISSING,
            )

        /** git@github.com:<owner>/<repo>.git 또는 https://github.com/<owner>/<repo>(.git) */
        val GITHUB_URL = Regex("^(?:git@github\\.com:|https://github\\.com/)([A-Za-z0-9._-]+)/([A-Za-z0-9._-]+?)(?:\\.git)?$")
    }
}
