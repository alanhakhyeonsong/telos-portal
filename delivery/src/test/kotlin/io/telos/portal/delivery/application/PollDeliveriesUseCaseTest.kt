package io.telos.portal.delivery.application

import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.mockk.every
import io.mockk.mockk
import io.telos.portal.common.http.ToolApiException
import io.telos.portal.delivery.application.port.outbound.cd.AppSyncState
import io.telos.portal.delivery.application.port.outbound.cd.SyncStateOutPort
import io.telos.portal.delivery.application.port.outbound.ci.CiBuild
import io.telos.portal.delivery.application.port.outbound.ci.CiBuildOutPort
import io.telos.portal.delivery.application.port.outbound.record.DeliveryRecordOutPort
import io.telos.portal.delivery.application.port.outbound.scm.DeployedImage
import io.telos.portal.delivery.application.port.outbound.scm.GitOpsRepositoryOutPort
import io.telos.portal.delivery.application.service.PollDeliveriesUseCase
import io.telos.portal.delivery.application.service.support.DeliveryReconciler
import io.telos.portal.delivery.application.service.support.DeliveryRecorder
import io.telos.portal.delivery.application.service.support.DeployEnvPolicy
import io.telos.portal.delivery.application.service.support.PollSettings
import io.telos.portal.delivery.domain.model.AppName
import io.telos.portal.delivery.domain.model.BuildResult
import io.telos.portal.delivery.domain.model.CommitSha
import io.telos.portal.delivery.domain.model.DeliveryCursor
import io.telos.portal.delivery.domain.model.DeliveryFixtures
import io.telos.portal.delivery.domain.model.DeliveryFixtures.SCOPE
import io.telos.portal.delivery.domain.model.DeliveryKey
import io.telos.portal.delivery.domain.model.DeliveryRecord
import io.telos.portal.delivery.domain.model.DeliveryScope
import io.telos.portal.delivery.domain.model.DeliveryStatus
import io.telos.portal.delivery.domain.model.EnvironmentId
import io.telos.portal.delivery.domain.model.GitRepository
import io.telos.portal.delivery.domain.model.HealthStatus
import io.telos.portal.delivery.domain.model.SyncStatus
import io.telos.portal.delivery.domain.model.TenantId
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

/**
 * 주기 조회. OutPort 는 목이지만 기록 저장소는 메모리 구현으로 둔다(관찰이 쌓인 결과 상태를 봐야 한다).
 * DeliveryRecorder(service/support)는 실제 것을 쓴다 (CLAUDE.md §7)
 */
class PollDeliveriesUseCaseTest :
    BehaviorSpec({
        val repo = GitRepository("o", "telos-gitops-team-a")
        val gitopsRevision = CommitSha("9".repeat(40))
        val older = CommitSha("1".repeat(40))
        val newer = CommitSha("2".repeat(40))

        fun state(
            scope: DeliveryScope = SCOPE,
            sync: SyncStatus = SyncStatus.SYNCED,
            health: HealthStatus = HealthStatus.HEALTHY,
            revision: CommitSha? = gitopsRevision,
        ) = AppSyncState(scope, repo, revision, sync, health, false, DeliveryFixtures.at(30))

        fun build(
            n: Long,
            sha: CommitSha,
            deployed: Boolean = true,
            result: BuildResult? = BuildResult.SUCCESS,
        ) = PollFixtures.build(n, sha, deployed, result)

        fun useCase(
            states: List<AppSyncState>,
            builds: CiBuildOutPort,
            images: GitOpsRepositoryOutPort,
            records: MemoryRecords,
        ): PollDeliveriesUseCase {
            val cd = mockk<SyncStateOutPort> { every { applications() } returns states }
            var t = DeliveryFixtures.at(40)
            val clock =
                object : Clock() {
                    override fun getZone() = ZoneOffset.UTC

                    override fun withZone(zone: java.time.ZoneId?) = this

                    // 기록마다 처음 본 시각이 달라야 대체 판정 순서가 정해진다
                    override fun instant(): Instant = t.also { t = t.plusSeconds(1) }
                }
            val recorder = DeliveryRecorder(records, clock)
            return PollDeliveriesUseCase(
                cd,
                PollSettings(EnvironmentId("alpha")).let {
                    DeliveryReconciler(builds, images, records, recorder, it, DeployEnvPolicy(it))
                },
            )
        }

        Given("빌드 두 개가 GitOps 에 반영됐고 뒤 커밋이 동기화·정상이다") {
            val records = MemoryRecords()
            val builds = FakeBuilds { listOf(build(2, newer), build(1, older)) }
            val images = FakeImages { if (it == SCOPE) DeployedImage(newer, null) else null }
            val poll = useCase(listOf(state()), builds, images, records)

            When("조회하면") {
                val report = poll.poll()
                Then("뒤 커밋은 DEPLOYED, 앞 커밋은 SUPERSEDED 다") {
                    records.status(newer) shouldBe DeliveryStatus.DEPLOYED
                    records.status(older) shouldBe DeliveryStatus.SUPERSEDED
                    report.targets shouldBe 1
                    report.failures.shouldBeEmpty()
                }
                Then("한 번 더 조회해도 바뀌는 것이 없다 (멱등)") {
                    poll.poll().changed shouldBe 0
                }
            }
        }

        Given("뒤 커밋을 배포했다가 GitOps 를 되돌려 앞 커밋이 다시 동기화됐다") {
            val records = MemoryRecords()
            val builds = FakeBuilds { listOf(build(2, newer), build(1, older)) }
            val images = FakeImages { if (it == SCOPE) DeployedImage(older, null) else null }
            val poll = useCase(listOf(state()), builds, images, records)
            When("조회하면") {
                poll.poll()
                Then("앞 커밋은 DEPLOYED, 되돌려진 뒤 커밋은 SUPERSEDED 다") {
                    records.status(older) shouldBe DeliveryStatus.DEPLOYED
                    records.status(newer) shouldBe DeliveryStatus.SUPERSEDED
                }
            }
        }

        Given("뒤 커밋이 GitOps 에 반영됐지만 동기화가 아직 그 커밋에 닿지 않았다") {
            val records = MemoryRecords()
            val builds = FakeBuilds { listOf(build(2, newer), build(1, older)) }
            val images = FakeImages { if (it == SCOPE) DeployedImage(older, null) else null }
            images.included = { false }
            val poll = useCase(listOf(state()), builds, images, records)
            When("조회하면") {
                poll.poll()
                Then("뒤 커밋은 GITOPS_APPLIED 로 남는다 (곧 배포될 수 있다)") {
                    records.status(older) shouldBe DeliveryStatus.DEPLOYED
                    records.status(newer) shouldBe DeliveryStatus.GITOPS_APPLIED
                }
            }
        }

        Given("빌드가 진행 중이고 앞 빌드는 실패했다") {
            val records = MemoryRecords()
            val builds = FakeBuilds { listOf(build(2, newer, result = null), build(1, older, result = BuildResult.FAILURE)) }
            val images = FakeImages { null }
            val poll = useCase(listOf(state()), builds, images, records)
            When("조회하면") {
                poll.poll()
                Then("진행 중은 BUILDING, 실패는 CI_FAILED 이고 동기화 관찰은 없다") {
                    records.status(newer) shouldBe DeliveryStatus.BUILDING
                    records.status(older) shouldBe DeliveryStatus.CI_FAILED
                }
            }
        }

        Given("첫 빌드 전이라 GitOps 도구가 아직 한 번도 동기화하지 못했다(리비전 없음)") {
            val records = MemoryRecords()
            val builds = FakeBuilds { listOf(build(1, newer, deployed = false, result = null)) }
            val images = FakeImages { error("리비전이 없으면 이미지 값 파일을 읽지 않는다") }
            val poll = useCase(listOf(state(sync = SyncStatus.UNKNOWN, revision = null)), builds, images, records)
            When("조회하면") {
                val report = poll.poll()
                Then("첫 빌드 진행은 기록하고 동기화 관찰은 하지 않는다") {
                    records.status(newer) shouldBe DeliveryStatus.BUILDING
                    report.failures.shouldBeEmpty()
                }
            }
        }

        Given("CI 자동 배포 환경이 아닌 앱이 있다") {
            val records = MemoryRecords()
            val beta = DeliveryScope(TenantId("team-a"), AppName("web"), EnvironmentId("beta"))
            val builds = FakeBuilds { error("CI 자동 배포 환경이 아니면 빌드를 읽지 않는다") }
            val images = FakeImages { if (it == beta) DeployedImage(newer, null) else null }
            val poll = useCase(listOf(state(beta)), builds, images, records)
            When("조회하면") {
                poll.poll()
                Then("빌드는 읽지 않고, 기록이 없는 커밋의 동기화로 기록을 열지 않는다") {
                    records.size() shouldBe 0
                }
            }
        }

        Given("앱 하나의 도구 호출이 실패한다") {
            val records = MemoryRecords()
            val other = DeliveryScope(TenantId("team-b"), AppName("api"), EnvironmentId("alpha"))
            val builds =
                FakeBuilds { tenant ->
                    if (tenant == TenantId("team-a")) throw ToolApiException("GET", "/job/team-a/job/web/job/main/api/json", 502)
                    listOf(build(1, older, deployed = false))
                }
            val images = FakeImages { null }
            val poll = useCase(listOf(state(), state(other)), builds, images, records)
            When("조회하면") {
                val report = poll.poll()
                Then("그 앱만 실패로 남기고(요약은 메서드·경로·상태) 다른 앱은 계속한다") {
                    report.failures.size shouldBe 1
                    report.failures[0].scope shouldBe SCOPE
                    report.failures[0].summary shouldContain "HTTP 502"
                    records.status(older, other) shouldBe DeliveryStatus.CI_SUCCEEDED
                }
            }
        }
    })

/** 시험용 빌드 포트 (value class 인자에 MockK any() 를 쓰면 검증 생성자가 임의 값으로 실패한다) */
class FakeBuilds(
    private val answer: (TenantId) -> List<CiBuild>,
) : CiBuildOutPort {
    /** Job 이 있는 앱. 기본은 모두 있다 */
    var jobs: (AppName) -> Boolean = { true }

    override fun recentBuilds(
        tenant: TenantId,
        app: AppName,
        limit: Int,
    ) = answer(tenant)

    override fun jobExists(
        tenant: TenantId,
        app: AppName,
    ) = jobs(app)
}

/** 시험용 이미지 값 포트 */
class FakeImages(
    private val answer: (DeliveryScope) -> DeployedImage?,
) : GitOpsRepositoryOutPort {
    /** 동기화된 리비전이 포함한 GitOps 커밋. 기본은 모두 포함 */
    var included: (CommitSha) -> Boolean = { true }

    override fun deployedImage(
        repository: GitRepository,
        scope: DeliveryScope,
        revision: CommitSha,
    ) = answer(scope)

    override fun includes(
        repository: GitRepository,
        revision: CommitSha,
        commit: CommitSha,
    ) = included(commit)

    /** GitOps 리비전 → 값 파일 원문 (롤백 시험) */
    val files = mutableMapOf<CommitSha, String>()

    /** 만든 커밋 (내용, 메시지) */
    val commits = mutableListOf<Pair<String, String>>()

    /** 만든 PR (브랜치, 제목) */
    val proposals = mutableListOf<Pair<String, String>>()

    /** 커밋·PR 에서 던질 예외 (충돌 시험) */
    var writeFailure: RuntimeException? = null

    override fun imageFile(
        repository: GitRepository,
        scope: DeliveryScope,
        revision: CommitSha,
    ) = files[revision]

    override fun commitImageFile(
        repository: GitRepository,
        scope: DeliveryScope,
        content: String,
        message: String,
    ): CommitSha {
        writeFailure?.let { throw it }
        commits += content to message
        return CommitSha("f".repeat(40))
    }

    override fun proposeImageFile(
        repository: GitRepository,
        scope: DeliveryScope,
        branch: String,
        content: String,
        title: String,
        body: String,
    ): String {
        writeFailure?.let { throw it }
        proposals += branch to title
        return "https://github.com/o/r/pull/1"
    }
}

/** 시험용 메모리 저장소 (DeliveryRecordOutPort 계약: 같은 키 한 번, version 조건부 갱신, 처음 본 시각 내림차순) */
class MemoryRecords : DeliveryRecordOutPort {
    private val rows = linkedMapOf<DeliveryKey, DeliveryRecord>()

    fun size() = rows.size

    /** 기록이 쌓인 범위 */
    fun scopes() = rows.keys.map { it.scope }.toSet()

    /** 그 커밋의 가장 새 빌드 기록 상태 */
    fun status(
        sha: CommitSha,
        scope: DeliveryScope = SCOPE,
    ) = latest(scope, sha)?.status

    /** 그 커밋 그 빌드의 기록 상태 */
    fun status(
        sha: CommitSha,
        build: Long,
        scope: DeliveryScope = SCOPE,
    ) = rows[DeliveryKey(scope, sha, build)]?.status

    override fun find(key: DeliveryKey) = rows[key]

    override fun latest(
        scope: DeliveryScope,
        commitSha: CommitSha,
    ) = rows.values
        .filter { it.key.scope == scope && it.key.commitSha == commitSha }
        .maxByOrNull { it.key.buildNumber ?: Long.MIN_VALUE }

    override fun insert(record: DeliveryRecord): Boolean {
        if (record.key in rows) return false
        rows[record.key] = record
        return true
    }

    override fun update(
        record: DeliveryRecord,
        expectedVersion: Long,
    ): Boolean {
        val cur = rows[record.key] ?: return false
        if (cur.version != expectedVersion) return false
        rows[record.key] =
            DeliveryRecord.restore(
                record.id,
                record.key,
                record.status,
                record.build,
                record.image,
                record.gitops,
                record.sync,
                record.deployedAt,
                record.firstSeenAt,
                record.updatedAt,
                expectedVersion + 1,
            )
        return true
    }

    override fun purge(
        cutoff: Instant,
        keepDeployed: Int,
    ): Int {
        val kept =
            rows.values
                .filter { it.status == DeliveryStatus.DEPLOYED }
                .groupBy { it.key.scope }
                .flatMap { (_, rs) -> rs.sortedByDescending { it.firstSeenAt }.take(keepDeployed) }
                .map { it.key }
                .toSet()
        val gone = rows.values.filter { it.firstSeenAt < cutoff && it.key !in kept }.map { it.key }
        gone.forEach { rows.remove(it) }
        return gone.size
    }

    fun put(record: DeliveryRecord) {
        rows[record.key] = record
    }

    override fun list(
        scope: DeliveryScope,
        limit: Int,
        after: DeliveryCursor?,
    ) = rows.values
        .filter { it.key.scope == scope }
        .sortedByDescending { it.firstSeenAt }
        .take(limit)
}
