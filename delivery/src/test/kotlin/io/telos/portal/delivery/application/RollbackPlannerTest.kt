package io.telos.portal.delivery.application

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import io.telos.portal.delivery.application.RolloutFakes.ALPHA
import io.telos.portal.delivery.application.service.support.RollbackPlanner
import io.telos.portal.delivery.domain.exception.NoRollbackTargetException
import io.telos.portal.delivery.domain.model.CommitSha
import io.telos.portal.delivery.domain.model.DeliveryKey
import io.telos.portal.delivery.domain.model.DeliveryRecord
import io.telos.portal.delivery.domain.model.GitOpsApplied
import io.telos.portal.delivery.domain.model.HealthStatus
import io.telos.portal.delivery.domain.model.SyncObserved
import io.telos.portal.delivery.domain.model.SyncStatus
import org.junit.jupiter.api.Test
import java.time.Instant
import java.util.UUID

/** 롤백 대상: Git 이 지금 배포보다 앞선(정지·중단) 커밋을 가리키면 지금 배포가 대상이다 (ADR 0035 PD-D8) */
class RollbackPlannerTest {
    private val planner = RollbackPlanner()
    private val t0 = Instant.parse("2026-11-30T01:00:00Z")
    private val older = CommitSha("0".repeat(40))
    private val stable = CommitSha("1".repeat(40))
    private val canary = CommitSha("2".repeat(40))

    private fun applied(
        sha: CommitSha,
        gitops: Char,
        at: Instant,
        build: Long? = null,
    ) = DeliveryRecord.open(
        UUID.randomUUID(),
        DeliveryKey(ALPHA, sha, build),
        GitOpsApplied(CommitSha(gitops.toString().repeat(40)), at),
        at,
    )!!

    private fun DeliveryRecord.synced(
        health: HealthStatus,
        at: Instant,
        gitops: Char? = null,
    ) = apply(
        SyncObserved(
            gitops?.let {
                CommitSha(it.toString().repeat(40))
            } ?: this.gitops!!.revision,
            SyncStatus.SYNCED,
            health,
            false,
            at,
        ),
        at,
    )!!

    private val base =
        listOf(
            applied(older, 'a', t0).synced(HealthStatus.HEALTHY, t0),
            applied(stable, 'b', t0.plusSeconds(600)).synced(HealthStatus.HEALTHY, t0.plusSeconds(600)),
        )

    @Test
    fun `앞선 커밋이 없으면 지금 배포 앞의 기록이고 지금 것은 지정할 수 없다 (기존 규칙)`() {
        planner.target(base, null).key.commitSha shouldBe older
        shouldThrow<NoRollbackTargetException> { planner.target(base, stable) }
    }

    @Test
    fun `정지 중(GITOPS_APPLIED)이나 중단(DEGRADED) 커밋이 더 새로우면 지금 배포가 기본 대상이고 지정도 된다`() {
        val paused = applied(canary, 'c', t0.plusSeconds(1200))
        planner.target(base + paused, null).key.commitSha shouldBe stable
        val aborted = paused.synced(HealthStatus.DEGRADED, t0.plusSeconds(1300))
        planner.target(base + aborted, null).key.commitSha shouldBe stable
        planner.target(base + aborted, stable).key.commitSha shouldBe stable
        planner.target(base + aborted, older).key.commitSha shouldBe older
    }

    @Test
    fun `되돌린 뒤 지금 배포가 다시 동기화되면 규칙이 끝난다`() {
        val aborted = applied(canary, 'c', t0.plusSeconds(1200)).synced(HealthStatus.DEGRADED, t0.plusSeconds(1300))
        val resynced = base[1].synced(HealthStatus.HEALTHY, t0.plusSeconds(1400), gitops = 'd')
        planner.target(listOf(base[0], resynced, aborted), null).key.commitSha shouldBe older
    }

    @Test
    fun `이전 빌드로 되돌린 커밋이 정지·중단되면 지금 배포가 기본 대상이고 되돌린 빌드는 후보가 아니다 (lessons-log 2026-12-06)`() {
        // 빌드 17(older) → 18(stable) 배포 뒤 17 로 되돌리는 커밋 'd' 가 카나리 20% 에서 정지했다. 17 은 이미 DEPLOYED 라 상태는 그대로다
        val b17 = applied(older, 'a', t0, build = 17).synced(HealthStatus.HEALTHY, t0)
        val b18 = applied(stable, 'b', t0.plusSeconds(600), build = 18).synced(HealthStatus.HEALTHY, t0.plusSeconds(600))
        val paused = b17.synced(HealthStatus.SUSPENDED, t0.plusSeconds(1200), gitops = 'd')
        paused.resyncPending shouldBe true
        planner.target(listOf(paused, b18), null).key shouldBe DeliveryKey(ALPHA, stable, 18)

        val aborted = paused.synced(HealthStatus.DEGRADED, t0.plusSeconds(1300), gitops = 'd')
        val records = listOf(aborted, b18)
        planner.target(records, null).key shouldBe DeliveryKey(ALPHA, stable, 18)
        planner.target(records, stable, 18).key.buildNumber shouldBe 18
        shouldThrow<NoRollbackTargetException> { planner.target(records, older, 17) }

        // 18 로 되돌린 커밋이 동기화되면 규칙이 끝나고, 17 은 다시 이전 후보다
        val back = b18.synced(HealthStatus.HEALTHY, t0.plusSeconds(1400), gitops = 'e')
        planner.target(listOf(aborted, back), null).key shouldBe DeliveryKey(ALPHA, older, 17)
    }

    @Test
    fun `모든 DEPLOYED 가 재동기화 대기면 그중 가장 최근이 지금 배포이고 앞섬은 없다`() {
        val b17 = applied(older, 'a', t0, build = 17).synced(HealthStatus.HEALTHY, t0)
        val b18 = applied(stable, 'b', t0.plusSeconds(600), build = 18).synced(HealthStatus.HEALTHY, t0.plusSeconds(600))
        val p17 = b17.synced(HealthStatus.DEGRADED, t0.plusSeconds(900), gitops = 'd')
        val p18 = b18.synced(HealthStatus.SUSPENDED, t0.plusSeconds(1200), gitops = 'e')
        DeliveryRecord.current(listOf(p17, p18))!!.key.buildNumber shouldBe 18
        planner.target(listOf(p17, p18), null).key.buildNumber shouldBe 17
    }

    @Test
    fun `같은 커밋의 재빌드는 빌드 번호로 고른다, 번호가 없으면 그 커밋의 가장 최근 후보다 (FX-D1)`() {
        val records =
            listOf(
                applied(stable, 'a', t0, build = 15).synced(HealthStatus.HEALTHY, t0),
                applied(stable, 'b', t0.plusSeconds(300), build = 16).synced(HealthStatus.HEALTHY, t0.plusSeconds(300)),
                applied(canary, 'c', t0.plusSeconds(600), build = 20).synced(HealthStatus.HEALTHY, t0.plusSeconds(600)),
            )
        planner.target(records, null).key shouldBe DeliveryKey(ALPHA, stable, 16)
        planner.target(records, stable).key.buildNumber shouldBe 16
        planner.target(records, stable, 15).key.buildNumber shouldBe 15
        shouldThrow<NoRollbackTargetException> { planner.target(records, stable, 99) }
        shouldThrow<NoRollbackTargetException> { planner.target(records, canary, 20) }
    }
}
