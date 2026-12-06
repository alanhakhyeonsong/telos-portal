package io.telos.portal.delivery.domain.model

import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.UUID

/**
 * 배포 기록 상태 (design.md §3.11.3): BUILDING → CI_SUCCEEDED → GITOPS_APPLIED → DEPLOYED.
 * 실패는 그 단계에 머문다(CI_FAILED, SYNC_FAILED, DEGRADED). SUPERSEDED 는 GitOps 에 반영됐지만 다른 소스 커밋이 배포돼 끝난 기록이다(뒤 커밋이 먼저 배포, GitOps 되돌리기).
 * stage 는 단계 순서다
 */
enum class DeliveryStatus(
    private val stage: Int,
    val failed: Boolean,
) {
    BUILDING(0, false),
    CI_FAILED(1, true),
    CI_SUCCEEDED(1, false),
    GITOPS_APPLIED(2, false),
    SYNC_FAILED(3, true),
    DEGRADED(3, true),
    DEPLOYED(3, false),
    SUPERSEDED(3, false),
    ;

    /**
     * 앞으로만 간다. 더 뒤 단계로 가거나, 같은 단계의 실패에서 다른 결과(재시도 성공, 다른 실패)로 간다.
     * 앞 단계로 되돌리는 관찰은 받지 않는다. 이벤트가 빠지면 단계를 건너뛸 수 있다(조회가 뒤 단계를 먼저 볼 때)
     */
    fun canAdvanceTo(next: DeliveryStatus): Boolean = next.stage > stage || (next.stage == stage && failed && next != this)

    fun sameStage(other: DeliveryStatus): Boolean = stage == other.stage
}

enum class BuildResult { SUCCESS, FAILURE, ABORTED }

/** GitOps 도구의 동기화 상태 */
enum class SyncStatus { SYNCED, OUT_OF_SYNC, UNKNOWN }

/** GitOps 도구의 앱 건강 상태 */
enum class HealthStatus { HEALTHY, PROGRESSING, DEGRADED, SUSPENDED, MISSING, UNKNOWN }

data class BuildInfo(
    val number: Long,
    /** 끝나기 전이면 null */
    val result: BuildResult?,
    /** 시작 이벤트를 받지 못했으면 null */
    val startedAt: Instant?,
    val finishedAt: Instant?,
)

data class ImageInfo(
    val digest: ImageDigest,
    /** 서명을 확인하지 못했으면 null */
    val signed: Boolean?,
)

data class GitOpsInfo(
    val revision: CommitSha,
    val appliedAt: Instant,
)

data class SyncInfo(
    val revision: CommitSha,
    val sync: SyncStatus,
    val health: HealthStatus,
    val observedAt: Instant,
)

/** 목록에서의 위치. 정렬은 처음 본 시각 내림차순, 같으면 id 내림차순이다 */
data class DeliveryCursor(
    val firstSeenAt: Instant,
    val id: UUID,
)

/**
 * 배포 기록 (design.md §3.11.3). 빌드 하나(커밋 + 빌드 번호, 이미지 하나)가 한 환경에 닿기까지를 한 행으로 추적한다(FX-D1).
 * 상태는 관찰(apply)로만 바뀌고 앞으로만 간다. 생성자는 닫고 open(첫 관찰)·restore(저장소)로만 만든다.
 * deployedAt 은 처음 DEPLOYED 가 된 동기화 관찰 시각이다. 롤백으로 다시 동기화돼도 바꾸지 않는다(배포 전후 비교의 기준, 계획 B4).
 * version 은 저장소의 낙관적 잠금 값이다
 */
@ConsistentCopyVisibility
data class DeliveryRecord private constructor(
    val id: UUID,
    val key: DeliveryKey,
    val status: DeliveryStatus,
    val build: BuildInfo?,
    val image: ImageInfo?,
    val gitops: GitOpsInfo?,
    val sync: SyncInfo?,
    val deployedAt: Instant?,
    val firstSeenAt: Instant,
    val updatedAt: Instant,
    val version: Long,
) {
    val cursor: DeliveryCursor get() = DeliveryCursor(firstSeenAt, id)

    /** 관찰을 반영한 새 기록. 되돌리거나 이 기록과 관계없는 관찰이면 null(무시) */
    fun apply(
        observation: DeliveryObservation,
        now: Instant,
    ): DeliveryRecord? {
        val next = target(observation) ?: return null
        // 배포된 기록이 다시 동기화됐다(롤백으로 되돌아옴, 앱과 관계없는 GitOps 커밋). 상태는 그대로 두고 동기화 정보만 새로 한다.
        // "지금 배포 중인 커밋"은 동기화 관찰이 가장 최근인 DEPLOYED 기록이다. 같은 리비전의 반복 관찰은 무시한다(조회마다 쓰지 않게)
        if (observation is SyncObserved && next == DeliveryStatus.DEPLOYED && status == DeliveryStatus.DEPLOYED) {
            return if (sync?.revision != observation.revision) filled(observation, next, now) else null
        }
        if (!status.canAdvanceTo(next)) return null
        // 같은 단계의 CI 재시도(실패 → 성공)는 더 새 빌드여야 한다. 늦게 온 옛 빌드 결과로 바꾸지 않는다
        if (observation is BuildFinished && next.sameStage(status) && observation.buildNumber <= (build?.number ?: Long.MIN_VALUE)) {
            return null
        }
        return filled(observation, next, now)
    }

    private fun target(o: DeliveryObservation): DeliveryStatus? =
        when (o) {
            // 다른 빌드의 관찰은 이 기록 것이 아니다(재빌드는 새 기록이다). 빌드 번호를 모르고 연 기록은 첫 빌드 관찰을 받는다
            is BuildStarted -> DeliveryStatus.BUILDING.takeIf { ownBuild(o.buildNumber) }
            is BuildFinished ->
                (
                    if (o.result ==
                        BuildResult.SUCCESS
                    ) {
                        DeliveryStatus.CI_SUCCEEDED
                    } else {
                        DeliveryStatus.CI_FAILED
                    }
                ).takeIf { ownBuild(o.buildNumber) }
            is GitOpsApplied -> DeliveryStatus.GITOPS_APPLIED
            // 이 기록(소스 커밋)의 동기화인지는 부르는 쪽이 리비전의 이미지 값 파일로 정했다
            is SyncObserved -> syncTarget(o)
            // GitOps 에 반영됐는데 동기화를 보지 못한 기록만 끝낸다. 그 전 단계 기록은 아직 진행 중일 수 있다.
            // 같은 커밋의 다른 빌드가 배포돼도 끝난다(재빌드가 앞 빌드를 밀어냄)
            is Superseded -> if (status == DeliveryStatus.GITOPS_APPLIED && o.by != key) DeliveryStatus.SUPERSEDED else null
        }

    /** 빌드 번호 없이 연 기록이 첫 빌드 관찰을 받으면 그 번호가 키가 된다(저장소 열 build_number 와 같게) */
    private fun ownKey(number: Long): DeliveryKey = if (key.buildNumber == null) key.copy(buildNumber = number) else key

    private fun ownBuild(number: Long): Boolean = (key.buildNumber ?: build?.number ?: number) == number

    private fun syncTarget(o: SyncObserved): DeliveryStatus? =
        when {
            o.operationFailed -> DeliveryStatus.SYNC_FAILED
            o.sync == SyncStatus.SYNCED && o.health == HealthStatus.HEALTHY -> DeliveryStatus.DEPLOYED
            o.sync == SyncStatus.SYNCED && o.health == HealthStatus.DEGRADED -> DeliveryStatus.DEGRADED
            // 진행 중(Progressing, OutOfSync 등)은 상태를 바꾸지 않는다
            else -> null
        }

    private fun filled(
        o: DeliveryObservation,
        next: DeliveryStatus,
        now: Instant,
    ): DeliveryRecord =
        when (o) {
            is BuildStarted ->
                copy(
                    key = ownKey(o.buildNumber),
                    status = next,
                    build = BuildInfo(o.buildNumber, null, o.at, null),
                    updatedAt = now,
                )
            is BuildFinished ->
                copy(
                    key = ownKey(o.buildNumber),
                    status = next,
                    build =
                        BuildInfo(
                            o.buildNumber,
                            o.result,
                            o.startedAt ?: build?.takeIf { it.number == o.buildNumber }?.startedAt,
                            o.at,
                        ),
                    image = o.image ?: image,
                    updatedAt = now,
                )
            is GitOpsApplied -> copy(status = next, gitops = GitOpsInfo(o.revision, o.at), updatedAt = now)
            is SyncObserved ->
                copy(
                    status = next,
                    sync = SyncInfo(o.revision, o.sync, o.health, o.at),
                    deployedAt = deployedAt ?: o.at.takeIf { next == DeliveryStatus.DEPLOYED },
                    updatedAt = now,
                )
            is Superseded -> copy(status = next, updatedAt = now)
        }

    companion object {
        /**
         * 첫 관찰로 기록을 연다. 동기화·대체 관찰로는 열지 않는다(빌드나 GitOps 반영을 본 커밋만 추적한다): null.
         * 시각은 마이크로초로 자른다(저장소 정밀도와 같아야 목록 커서가 정확히 이어진다)
         */
        fun open(
            id: UUID,
            key: DeliveryKey,
            observation: DeliveryObservation,
            now: Instant,
        ): DeliveryRecord? {
            if (observation is SyncObserved || observation is Superseded) return null
            val seen = now.truncatedTo(ChronoUnit.MICROS)
            val blank = DeliveryRecord(id, key, DeliveryStatus.BUILDING, null, null, null, null, null, seen, seen, INITIAL_VERSION)
            return blank.filled(observation, blank.target(observation) ?: return null, seen)
        }

        /** 저장소에서 읽은 값으로 되살린다 (나가는 어댑터 전용) */
        @Suppress("LongParameterList")
        fun restore(
            id: UUID,
            key: DeliveryKey,
            status: DeliveryStatus,
            build: BuildInfo?,
            image: ImageInfo?,
            gitops: GitOpsInfo?,
            sync: SyncInfo?,
            deployedAt: Instant?,
            firstSeenAt: Instant,
            updatedAt: Instant,
            version: Long,
        ) = DeliveryRecord(id, key, status, build, image, gitops, sync, deployedAt, firstSeenAt, updatedAt, version)

        const val INITIAL_VERSION = 0L
    }
}
