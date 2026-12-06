package io.telos.portal.delivery.domain.model

import java.time.Instant
import java.util.UUID

/** 시험용 키·관찰 */
object DeliveryFixtures {
    val T0: Instant = Instant.parse("2026-11-24T01:00:00Z")
    val SOURCE = CommitSha("a".repeat(40))
    val GITOPS = CommitSha("b".repeat(40))
    val OTHER_GITOPS = CommitSha("c".repeat(40))
    val DIGEST = ImageDigest("sha256:" + "d".repeat(64))
    val SCOPE = DeliveryScope(TenantId("team-a"), AppName("web"), EnvironmentId("alpha"))
    val KEY = DeliveryKey(SCOPE, SOURCE, 1)

    fun at(minutes: Long): Instant = T0.plusSeconds(minutes * 60)

    fun started(n: Long = 1) = BuildStarted(n, at(0))

    fun finished(
        n: Long = 1,
        result: BuildResult = BuildResult.SUCCESS,
    ) = BuildFinished(n, result, if (result == BuildResult.SUCCESS) ImageInfo(DIGEST, true) else null, at(5))

    fun applied(revision: CommitSha = GITOPS) = GitOpsApplied(revision, at(6))

    fun sync(
        sync: SyncStatus = SyncStatus.SYNCED,
        health: HealthStatus = HealthStatus.HEALTHY,
        failed: Boolean = false,
        revision: CommitSha = GITOPS,
    ) = SyncObserved(revision, sync, health, failed, at(8))

    fun open(first: DeliveryObservation = started()): DeliveryRecord = DeliveryRecord.open(UUID.randomUUID(), KEY, first, T0)!!

    /** 관찰을 차례로 반영한다. 무시된 관찰은 앞 기록을 그대로 둔다 */
    fun DeliveryRecord.then(vararg observations: DeliveryObservation): DeliveryRecord =
        observations.fold(this) { r, o -> r.apply(o, at(10)) ?: r }
}
