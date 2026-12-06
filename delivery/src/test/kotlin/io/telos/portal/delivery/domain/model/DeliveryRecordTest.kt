package io.telos.portal.delivery.domain.model

import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.telos.portal.delivery.domain.model.DeliveryFixtures.DIGEST
import io.telos.portal.delivery.domain.model.DeliveryFixtures.GITOPS
import io.telos.portal.delivery.domain.model.DeliveryFixtures.KEY
import io.telos.portal.delivery.domain.model.DeliveryFixtures.OTHER_GITOPS
import io.telos.portal.delivery.domain.model.DeliveryFixtures.T0
import io.telos.portal.delivery.domain.model.DeliveryFixtures.applied
import io.telos.portal.delivery.domain.model.DeliveryFixtures.finished
import io.telos.portal.delivery.domain.model.DeliveryFixtures.open
import io.telos.portal.delivery.domain.model.DeliveryFixtures.started
import io.telos.portal.delivery.domain.model.DeliveryFixtures.sync
import io.telos.portal.delivery.domain.model.DeliveryFixtures.then
import org.junit.jupiter.api.Test
import java.time.Instant
import java.util.UUID

/** 상태 전이 규칙 (design.md §3.11.3, 5-5 계획서 D): 앞으로만 간다, 되돌리는 관찰은 무시한다 */
class DeliveryRecordTest {
    @Test
    fun `정상 흐름은 BUILDING, CI_SUCCEEDED, GITOPS_APPLIED, DEPLOYED 로 간다`() {
        val r = open()
        r.status shouldBe DeliveryStatus.BUILDING
        r.build shouldBe BuildInfo(1, null, DeliveryFixtures.at(0), null)

        val ci = r.apply(finished(), T0).shouldNotBeNull()
        ci.status shouldBe DeliveryStatus.CI_SUCCEEDED
        ci.build!!.startedAt shouldBe DeliveryFixtures.at(0)
        ci.image shouldBe ImageInfo(DIGEST, true)

        val gitops = ci.apply(applied(), T0).shouldNotBeNull()
        gitops.status shouldBe DeliveryStatus.GITOPS_APPLIED
        gitops.gitops!!.revision shouldBe GITOPS

        val deployed = gitops.apply(sync(), T0).shouldNotBeNull()
        deployed.status shouldBe DeliveryStatus.DEPLOYED
        deployed.sync!!.health shouldBe HealthStatus.HEALTHY
        deployed.id shouldBe r.id
        deployed.firstSeenAt shouldBe r.firstSeenAt
    }

    @Test
    fun `deployedAt 은 처음 DEPLOYED 가 된 동기화 시각이고 롤백 재동기화로 바뀌지 않는다`() {
        val gitops = open().then(finished(), applied())
        gitops.deployedAt.shouldBeNull()
        // 진행 중·실패 동기화는 배포 시각을 남기지 않는다
        gitops.apply(sync(health = HealthStatus.DEGRADED), T0)!!.deployedAt.shouldBeNull()
        gitops.apply(sync(failed = true), T0)!!.deployedAt.shouldBeNull()

        val deployed = gitops.apply(sync(), T0).shouldNotBeNull()
        deployed.deployedAt shouldBe DeliveryFixtures.at(8)

        val later = SyncObserved(OTHER_GITOPS, SyncStatus.SYNCED, HealthStatus.HEALTHY, false, DeliveryFixtures.at(60))
        val again = deployed.apply(later, T0).shouldNotBeNull()
        again.sync!!.observedAt shouldBe DeliveryFixtures.at(60)
        again.deployedAt shouldBe DeliveryFixtures.at(8)
    }

    @Test
    fun `DEGRADED 뒤 회복해 DEPLOYED 가 되면 그때가 배포 시각이다`() {
        val degraded = open().then(finished(), applied(), sync(health = HealthStatus.DEGRADED))
        val recovered = SyncObserved(GITOPS, SyncStatus.SYNCED, HealthStatus.HEALTHY, false, DeliveryFixtures.at(20))
        degraded.apply(recovered, T0)!!.deployedAt shouldBe DeliveryFixtures.at(20)
    }

    @Test
    fun `앞 단계로 되돌리는 관찰은 무시한다`() {
        val deployed = open().then(finished(), applied(), sync())
        deployed.apply(started(2), T0).shouldBeNull()
        deployed.apply(finished(2, BuildResult.FAILURE), T0).shouldBeNull()
        deployed.apply(applied(), T0).shouldBeNull()
        deployed.apply(sync(health = HealthStatus.DEGRADED), T0).shouldBeNull()
        // 같은 리비전의 반복 관찰은 무시하고, 다른 리비전으로 다시 동기화되면(롤백으로 되돌아옴) 동기화 정보만 새로 한다
        deployed.apply(sync(), T0).shouldBeNull()
        val again = deployed.apply(sync(revision = OTHER_GITOPS), T0).shouldNotBeNull()
        again.status shouldBe DeliveryStatus.DEPLOYED
        again.sync!!.revision shouldBe OTHER_GITOPS
        open().then(finished()).apply(started(), T0).shouldBeNull()
    }

    @Test
    fun `배포된 기록을 새 리비전이 다시 가리키는데 정상이 아니면 재동기화 대기로 남고, 정상이 되면 끝난다`() {
        val deployed = open().then(finished(), applied(), sync())
        deployed.resyncPending shouldBe false
        // 지금 배포의 같은 리비전 일시 비정상은 무시한다
        deployed.apply(sync(health = HealthStatus.PROGRESSING), T0).shouldBeNull()

        // 롤백 커밋이 카나리 정지(Suspended)에 걸렸다
        val paused = deployed.apply(sync(health = HealthStatus.SUSPENDED, revision = OTHER_GITOPS), T0).shouldNotBeNull()
        paused.status shouldBe DeliveryStatus.DEPLOYED
        paused.resyncPending shouldBe true
        paused.sync!!.revision shouldBe OTHER_GITOPS
        paused.deployedAt shouldBe deployed.deployedAt
        // 같은 관찰 반복은 쓰지 않고, 중단(Degraded)으로 바뀌면 쓴다
        paused.apply(sync(health = HealthStatus.SUSPENDED, revision = OTHER_GITOPS), T0).shouldBeNull()
        val aborted = paused.apply(sync(health = HealthStatus.DEGRADED, revision = OTHER_GITOPS), T0).shouldNotBeNull()
        aborted.resyncPending shouldBe true
        // 동기화 실패·OutOfSync·알 수 없음은 쓰지 않는다
        aborted.apply(sync(failed = true, revision = OTHER_GITOPS), T0).shouldBeNull()
        aborted.apply(sync(sync = SyncStatus.OUT_OF_SYNC, health = HealthStatus.HEALTHY, revision = OTHER_GITOPS), T0).shouldBeNull()
        aborted.apply(sync(health = HealthStatus.UNKNOWN, revision = GITOPS), T0).shouldBeNull()

        // 끝까지 진행하면 같은 리비전이어도 정상 관찰을 받아 대기가 끝난다
        val promoted = aborted.apply(sync(revision = OTHER_GITOPS), T0).shouldNotBeNull()
        promoted.resyncPending shouldBe false
        promoted.apply(sync(revision = OTHER_GITOPS), T0).shouldBeNull()
    }

    @Test
    fun `다른 빌드의 관찰은 받지 않는다 (같은 커밋 재빌드는 새 기록, FX-D1)`() {
        val rebuilt = ImageDigest("sha256:" + "e".repeat(64))
        val deployed = open().then(finished(), applied(), sync())
        deployed.apply(BuildFinished(2, BuildResult.SUCCESS, ImageInfo(rebuilt, true), T0), T0).shouldBeNull()
        deployed.apply(started(2), T0).shouldBeNull()
        open().then(finished()).apply(finished(2), T0).shouldBeNull()
        open().apply(started(2), T0).shouldBeNull()
        // 빌드 번호 없는 키로 연 기록은 첫 빌드 관찰의 번호를 자기 빌드로 삼고, 다른 번호는 받지 않는다
        val unknown = DeliveryRecord.open(UUID.randomUUID(), DeliveryKey(KEY.scope, KEY.commitSha), started(3), T0)!!
        unknown.apply(finished(4), T0).shouldBeNull()
        unknown.apply(finished(3), T0)!!.status shouldBe DeliveryStatus.CI_SUCCEEDED
    }

    @Test
    fun `이벤트가 빠지면 단계를 건너뛴다 (조회가 뒤 단계를 먼저 본다)`() {
        open().apply(applied(), T0)!!.status shouldBe DeliveryStatus.GITOPS_APPLIED
        DeliveryRecord.open(UUID.randomUUID(), KEY, applied(), T0)!!.status shouldBe DeliveryStatus.GITOPS_APPLIED
        DeliveryRecord
            .open(UUID.randomUUID(), KEY, finished(), T0)!!
            .build!!
            .startedAt
            .shouldBeNull()
    }

    @Test
    fun `CI 실패는 그 빌드 기록에 머문다, 재시도 빌드는 새 기록이고 같은 번호의 다른 결과는 무시한다`() {
        val failed = open().then(finished(1, BuildResult.FAILURE))
        failed.status shouldBe DeliveryStatus.CI_FAILED
        failed.image.shouldBeNull()
        failed.apply(finished(1, BuildResult.SUCCESS), T0).shouldBeNull()
        failed.apply(finished(2, BuildResult.SUCCESS), T0).shouldBeNull()
        open().then(finished(1, BuildResult.ABORTED)).status shouldBe DeliveryStatus.CI_FAILED
    }

    @Test
    fun `동기화 관찰은 리비전과 관계없이 받고(소스 커밋 풀이는 조회가 한다), 진행 중은 상태를 바꾸지 않는다`() {
        val applied = open().then(finished(), applied())
        applied.apply(sync(revision = OTHER_GITOPS), T0)!!.status shouldBe DeliveryStatus.DEPLOYED
        applied.apply(sync(health = HealthStatus.PROGRESSING), T0).shouldBeNull()
        applied.apply(sync(sync = SyncStatus.OUT_OF_SYNC), T0).shouldBeNull()
        open().then(finished()).apply(sync(), T0)!!.status shouldBe DeliveryStatus.DEPLOYED
        DeliveryRecord.open(UUID.randomUUID(), KEY, sync(), T0).shouldBeNull()
    }

    @Test
    fun `GitOps 에만 반영된 기록은 뒤 커밋이 동기화되면 SUPERSEDED 로 끝나고, 다른 단계는 그대로 둔다`() {
        val later = DeliveryKey(KEY.scope, CommitSha("e".repeat(40)), 7)
        val applied = open().then(finished(), applied())
        val superseded = applied.apply(Superseded(later, T0), T0).shouldNotBeNull()
        superseded.status shouldBe DeliveryStatus.SUPERSEDED
        superseded.apply(sync(), T0).shouldBeNull()
        open().apply(Superseded(later, T0), T0).shouldBeNull()
        open().then(finished()).apply(Superseded(later, T0), T0).shouldBeNull()
        open().then(finished(), applied(), sync()).apply(Superseded(later, T0), T0).shouldBeNull()
        applied.apply(Superseded(KEY, T0), T0).shouldBeNull()
        // 같은 커밋의 다른 빌드가 배포되면 끝난다 (재빌드가 앞 빌드를 밀어냄)
        applied.apply(Superseded(KEY.copy(buildNumber = 2), T0), T0)!!.status shouldBe DeliveryStatus.SUPERSEDED
        DeliveryRecord.open(UUID.randomUUID(), KEY, Superseded(later, T0), T0).shouldBeNull()
    }

    @Test
    fun `조회가 준 빌드 시작 시각을 끝 관찰에서 채운다`() {
        val r = DeliveryRecord.open(UUID.randomUUID(), KEY, BuildFinished(1, BuildResult.SUCCESS, null, T0, DeliveryFixtures.at(-5)), T0)!!
        r.build!!.startedAt shouldBe DeliveryFixtures.at(-5)
    }

    @Test
    fun `동기화 실패와 비정상은 그 단계에 머물고, 다시 정상이 되면 DEPLOYED 로 간다`() {
        val applied = open().then(finished(), applied())
        val failed = applied.apply(sync(failed = true), T0).shouldNotBeNull()
        failed.status shouldBe DeliveryStatus.SYNC_FAILED
        val degraded = failed.apply(sync(health = HealthStatus.DEGRADED), T0).shouldNotBeNull()
        degraded.status shouldBe DeliveryStatus.DEGRADED
        degraded.apply(sync(health = HealthStatus.DEGRADED), T0).shouldBeNull()
        degraded.apply(sync(), T0)!!.status shouldBe DeliveryStatus.DEPLOYED
    }

    @Test
    fun `처음 본 시각은 마이크로초로 자른다`() {
        val r = DeliveryRecord.open(UUID.randomUUID(), KEY, started(), Instant.parse("2026-11-24T01:00:00.123456789Z"))!!
        r.firstSeenAt shouldBe Instant.parse("2026-11-24T01:00:00.123456Z")
        r.version shouldBe 0
    }

    @Test
    fun `상태 순서 규칙`() {
        DeliveryStatus.BUILDING.canAdvanceTo(DeliveryStatus.DEPLOYED) shouldBe true
        DeliveryStatus.DEPLOYED.canAdvanceTo(DeliveryStatus.DEGRADED) shouldBe false
        DeliveryStatus.CI_SUCCEEDED.canAdvanceTo(DeliveryStatus.CI_FAILED) shouldBe false
        DeliveryStatus.CI_FAILED.canAdvanceTo(DeliveryStatus.CI_SUCCEEDED) shouldBe true
        DeliveryStatus.CI_FAILED.canAdvanceTo(DeliveryStatus.CI_FAILED) shouldBe false
        DeliveryStatus.SYNC_FAILED.canAdvanceTo(DeliveryStatus.DEGRADED) shouldBe true
    }
}
