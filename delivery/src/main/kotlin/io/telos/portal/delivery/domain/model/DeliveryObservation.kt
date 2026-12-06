package io.telos.portal.delivery.domain.model

import java.time.Instant

/**
 * 배포 기록을 바꾸는 관찰 하나. 출처는 도구 이벤트(Jenkins 빌드 이벤트, Argo CD notifications)와 주기 조회다.
 * 이벤트는 순서가 바뀌거나 빠질 수 있다. 기록은 앞으로만 가고(DeliveryRecord.apply), 주기 조회가 실제 상태로 맞춘다 (design.md §3.11.3)
 */
sealed interface DeliveryObservation {
    /** 도구가 그 일이 일어났다고 알린 시각 */
    val at: Instant
}

/** CI 빌드가 시작됐다 */
data class BuildStarted(
    val buildNumber: Long,
    override val at: Instant,
) : DeliveryObservation

/** CI 빌드가 끝났다. 성공이면 이미지(index digest, 서명 여부)를 함께 싣는다. 조회는 시작 시각도 안다 */
data class BuildFinished(
    val buildNumber: Long,
    val result: BuildResult,
    val image: ImageInfo?,
    override val at: Instant,
    val startedAt: Instant? = null,
) : DeliveryObservation

/** CI 봇이 GitOps 저장소에 이 커밋의 이미지를 반영했다 */
data class GitOpsApplied(
    val revision: CommitSha,
    override val at: Instant,
) : DeliveryObservation

/**
 * GitOps 도구가 본 동기화 상태. revision 은 동기화된 GitOps 저장소 커밋이다(그 저장소 main 의 최신 커밋이라 앱과 관계없는 커밋일 수 있다).
 * 어느 소스 커밋의 관찰인지는 부르는 쪽이 그 리비전의 이미지 값 파일(trace.sourceSha)로 정한다 (2026-11-24 실측)
 */
data class SyncObserved(
    val revision: CommitSha,
    val sync: SyncStatus,
    val health: HealthStatus,
    /** 동기화 작업 자체가 실패했다 (매니페스트 오류, 승인 거부 등) */
    val operationFailed: Boolean,
    override val at: Instant,
) : DeliveryObservation

/**
 * 이 기록의 GitOps 커밋을 포함한 리비전이 동기화됐는데 배포된 것은 다른 기록(by: 다른 커밋, 또는 같은 커밋의 다른 빌드)이다.
 * 배포되지 못하고 밀려난 기록을 끝낸다
 */
data class Superseded(
    val by: DeliveryKey,
    override val at: Instant,
) : DeliveryObservation
