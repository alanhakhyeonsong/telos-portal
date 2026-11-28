package io.telos.portal.delivery.application

import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.telos.portal.delivery.application.port.inbound.app.AppKey
import io.telos.portal.delivery.application.port.outbound.cd.AppSyncState
import io.telos.portal.delivery.application.port.outbound.cd.SyncStateOutPort
import io.telos.portal.delivery.application.port.outbound.ci.CiBuild
import io.telos.portal.delivery.application.port.outbound.ci.CiBuildOutPort
import io.telos.portal.delivery.application.port.outbound.ci.CiDeployment
import io.telos.portal.delivery.application.port.outbound.scm.DeployedImage
import io.telos.portal.delivery.application.service.BuildSourceUseCase
import io.telos.portal.delivery.application.service.support.BuildPublishers
import io.telos.portal.delivery.application.service.support.DeliveryReconciler
import io.telos.portal.delivery.application.service.support.DeliveryRecorder
import io.telos.portal.delivery.application.service.support.DeployEnvPolicy
import io.telos.portal.delivery.application.service.support.PollSettings
import io.telos.portal.delivery.domain.model.AppName
import io.telos.portal.delivery.domain.model.BuildResult
import io.telos.portal.delivery.domain.model.CommitSha
import io.telos.portal.delivery.domain.model.DeliveryFixtures
import io.telos.portal.delivery.domain.model.DeliveryKey
import io.telos.portal.delivery.domain.model.DeliveryScope
import io.telos.portal.delivery.domain.model.DeliveryStatus
import io.telos.portal.delivery.domain.model.EnvironmentId
import io.telos.portal.delivery.domain.model.GitRepository
import io.telos.portal.delivery.domain.model.HealthStatus
import io.telos.portal.delivery.domain.model.ImageInfo
import io.telos.portal.delivery.domain.model.SyncStatus
import io.telos.portal.delivery.domain.model.TenantId
import org.junit.jupiter.api.Test
import java.time.Clock
import java.time.ZoneOffset

/**
 * 다른 앱 빌드가 이미지를 함께 게시하는 앱(파이프라인 alsoPublish, 예: portal-api 빌드가 portal-provisioner 도 게시).
 * 게시한 앱은 값 파일 trace.buildId 로 찾고, 그 앱의 빌드로 기록을 연다. GitOps 반영은 deploy.json apps 에 이 앱이 있을 때만이다
 */
class AlsoPublishedDeliveryTest {
    private val tenant = TenantId("platform")
    private val api = AppName("portal-api")
    private val provisioner = AppName("portal-provisioner")
    private val env = EnvironmentId("mgmt-kr1")
    private val sha = CommitSha("3".repeat(40))
    private val gitopsCommit = CommitSha("4".repeat(40))
    private val settings = PollSettings(env)

    /** 앱마다 다른 빌드를 주는 CI 포트. 물어본 앱을 남긴다 */
    private class AppBuilds(
        private val byApp: Map<AppName, List<CiBuild>>,
    ) : CiBuildOutPort {
        val asked = mutableListOf<AppName>()

        override fun recentBuilds(
            tenant: TenantId,
            app: AppName,
            limit: Int,
        ) = byApp[app].orEmpty().also { asked += app }

        override fun jobExists(
            tenant: TenantId,
            app: AppName,
        ) = app in byApp
    }

    private fun state(app: AppName) =
        AppSyncState(
            DeliveryScope(tenant, app, env),
            GitRepository("o", "telos-gitops-platform"),
            gitopsCommit,
            SyncStatus.SYNCED,
            HealthStatus.HEALTHY,
            false,
            DeliveryFixtures.at(30),
            true,
        )

    private fun build(apps: List<AppName>) =
        CiBuild(
            19,
            sha,
            DeliveryFixtures.at(1),
            DeliveryFixtures.at(5),
            BuildResult.SUCCESS,
            ImageInfo(DeliveryFixtures.DIGEST, true),
            CiDeployment(env, gitopsCommit, apps),
        )

    private fun reconciler(
        builds: CiBuildOutPort,
        records: MemoryRecords,
        buildId: String,
    ) = DeliveryReconciler(
        builds,
        FakeImages { DeployedImage(sha, DeliveryFixtures.DIGEST, buildId) },
        records,
        DeliveryRecorder(records, Clock.fixed(DeliveryFixtures.at(31), ZoneOffset.UTC)),
        settings,
        DeployEnvPolicy(settings),
    )

    @Test
    fun `게시한 앱의 빌드로 기록을 열고, 그 빌드가 이 앱도 썼으면 배포까지 이어진다`() {
        val builds = AppBuilds(mapOf(api to listOf(build(listOf(api, provisioner)))))
        val records = MemoryRecords()
        reconciler(builds, records, "jenkins-platform-portal-api-main-19").reconcile(state(provisioner))

        builds.asked shouldBe listOf(api)
        val record = records.find(DeliveryKey(DeliveryScope(tenant, provisioner, env), sha))!!
        record.status shouldBe DeliveryStatus.DEPLOYED
        record.build?.number shouldBe 19
        record.gitops shouldNotBe null
    }

    @Test
    fun `이 앱을 쓰지 않은 빌드, 진행 중, 실패, 배포하지 않은 빌드는 이 앱의 기록이 아니다`() {
        val others =
            listOf(
                build(listOf(api)).copy(number = 17, sourceSha = CommitSha("5".repeat(40))),
                build(emptyList()).copy(number = 16, sourceSha = CommitSha("6".repeat(40))),
                build(listOf(api, provisioner)).copy(number = 21, sourceSha = CommitSha("7".repeat(40)), finishedAt = null, result = null),
                build(
                    listOf(api, provisioner),
                ).copy(number = 20, sourceSha = CommitSha("8".repeat(40)), result = BuildResult.FAILURE, deployment = null),
            )
        val records = MemoryRecords()
        reconciler(AppBuilds(mapOf(api to others)), records, "jenkins-platform-portal-api-main-19").reconcile(state(provisioner))

        records.size() shouldBe 0
    }

    @Test
    fun `자기 Job 의 빌드 ID 면 지금처럼 자기 빌드를 본다`() {
        val builds = AppBuilds(mapOf(api to listOf(build(emptyList()))))
        val records = MemoryRecords()
        reconciler(builds, records, "jenkins-platform-portal-api-main-19").reconcile(state(api))

        builds.asked shouldBe listOf(api)
        records.find(DeliveryKey(DeliveryScope(tenant, api, env), sha))!!.status shouldBe DeliveryStatus.DEPLOYED
    }

    @Test
    fun `빌드 ID 에서 게시한 앱을 찾는다 (팀, 배포 브랜치를 알고 있어 가운데가 앱 이름이다)`() {
        BuildPublishers.publisher(tenant, "main", "jenkins-platform-portal-api-main-19") shouldBe api
        BuildPublishers.publisher(TenantId("team-a"), "main", "jenkins-team-a-web-main-7") shouldBe AppName("web")
        listOf(
            null,
            "",
            "jenkins-other-portal-api-main-19",
            "jenkins-platform-portal-api-feature-19",
            "jenkins-platform-portal-api-main-x",
            "jenkins-platform--main-19",
            "jenkins-platform-Portal_API-main-19",
            "manual-edit",
        ).forEach { BuildPublishers.publisher(tenant, "main", it) shouldBe null }
    }

    @Test
    fun `빌드 출처는 자기 Job 이 있으면 ownJob, 없으면 배포된 값 파일로 게시한 앱을 준다`() {
        val builds = AppBuilds(mapOf(api to emptyList()))
        val sync =
            object : SyncStateOutPort {
                override fun applications() = listOf(state(api), state(provisioner))

                override fun application(name: String): AppSyncState? = null

                override fun application(scope: DeliveryScope): AppSyncState? = null
            }

        fun useCase(buildId: String?) =
            BuildSourceUseCase(builds, sync, FakeImages { DeployedImage(sha, null, buildId) }, DeployEnvPolicy(settings), settings)

        val own = useCase("jenkins-platform-portal-api-main-19").source(AppKey(tenant, api))
        own.ownJob shouldBe true
        own.publishedBy shouldBe null

        val published = useCase("jenkins-platform-portal-api-main-19").source(AppKey(tenant, provisioner))
        published.ownJob shouldBe false
        published.publishedBy shouldBe api

        useCase("manual-edit").source(AppKey(tenant, provisioner)).publishedBy shouldBe null
    }
}
