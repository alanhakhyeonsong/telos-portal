package io.telos.portal.delivery.adapter.history.restIn

import io.telos.portal.delivery.adapter.rollout.restIn.RolloutResponse
import io.telos.portal.delivery.domain.model.DeliveryRecord
import io.telos.portal.delivery.domain.model.RolloutView
import java.time.Instant

/** 배포 기록 응답 (CLAUDE.md §5-1). 열거 값은 UPPER_SNAKE_CASE, 시각은 ISO-8601 UTC, 아직 없는 단계는 null 이다 */
data class DeliveryResponse(
    val tenant: String,
    val app: String,
    val environment: String,
    val commitSha: String,
    /** BUILDING, CI_SUCCEEDED, GITOPS_APPLIED, DEPLOYED, CI_FAILED, SYNC_FAILED, DEGRADED, SUPERSEDED */
    val status: String,
    val build: DeliveryBuildResponse?,
    val image: DeliveryImageResponse?,
    val gitops: GitOpsResponse?,
    val sync: SyncResponse?,
    /** 처음 DEPLOYED 가 된 시각. 배포 전이거나 V4 이전 기록이라 알 수 없으면 null */
    val deployedAt: Instant?,
    val firstSeenAt: Instant,
    val updatedAt: Instant,
    /**
     * 점진 배포 상태 (ADR 0035, PD-D6). 상세에서 그 기록이 환경의 최신 기록이고 진행 중(GITOPS_APPLIED)일 때만 있다. 목록과 그 밖은 null.
     * 상태 기계는 그대로다: 카나리 정지(Suspended)는 GITOPS_APPLIED, 중단(Degraded)은 DEGRADED
     */
    val rollout: RolloutResponse?,
) {
    companion object {
        fun from(
            r: DeliveryRecord,
            rollout: RolloutView? = null,
        ) = DeliveryResponse(
            tenant = r.key.scope.tenant.value,
            app = r.key.scope.app.value,
            environment = r.key.scope.environment.value,
            commitSha = r.key.commitSha.value,
            status = r.status.name,
            build = r.build?.let { DeliveryBuildResponse(it.number, it.result?.name, it.startedAt, it.finishedAt) },
            image = r.image?.let { DeliveryImageResponse(it.digest.value, it.signed) },
            gitops = r.gitops?.let { GitOpsResponse(it.revision.value, it.appliedAt) },
            sync = r.sync?.let { SyncResponse(it.revision.value, it.sync.name, it.health.name, it.observedAt) },
            deployedAt = r.deployedAt,
            firstSeenAt = r.firstSeenAt,
            updatedAt = r.updatedAt,
            rollout = rollout?.let { RolloutResponse.from(it, null) },
        )
    }
}

data class DeliveryBuildResponse(
    val number: Long,
    /** SUCCESS, FAILURE, ABORTED. 진행 중이면 null */
    val result: String?,
    val startedAt: Instant?,
    val finishedAt: Instant?,
)

data class DeliveryImageResponse(
    val digest: String,
    /** 서명을 확인하지 못했으면 null */
    val signed: Boolean?,
)

data class GitOpsResponse(
    val revision: String,
    val appliedAt: Instant,
)

data class SyncResponse(
    val revision: String,
    /** SYNCED, OUT_OF_SYNC, UNKNOWN */
    val syncStatus: String,
    /** HEALTHY, PROGRESSING, DEGRADED, SUSPENDED, MISSING, UNKNOWN */
    val healthStatus: String,
    val observedAt: Instant,
)
