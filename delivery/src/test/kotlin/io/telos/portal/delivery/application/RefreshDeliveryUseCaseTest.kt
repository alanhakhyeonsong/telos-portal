package io.telos.portal.delivery.application

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.shouldBe
import io.telos.portal.common.http.ToolApiException
import io.telos.portal.delivery.application.port.inbound.refresh.DeliveryEvent
import io.telos.portal.delivery.application.port.inbound.refresh.RefreshOutcome
import io.telos.portal.delivery.application.port.outbound.cd.AppSyncState
import io.telos.portal.delivery.application.port.outbound.cd.SyncStateOutPort
import io.telos.portal.delivery.application.port.outbound.scm.DeployedImage
import io.telos.portal.delivery.application.service.RefreshDeliveryUseCase
import io.telos.portal.delivery.application.service.support.DeliveryReconciler
import io.telos.portal.delivery.application.service.support.DeliveryRecorder
import io.telos.portal.delivery.application.service.support.DeployEnvPolicy
import io.telos.portal.delivery.application.service.support.PollSettings
import io.telos.portal.delivery.domain.exception.InvalidIdentifierException
import io.telos.portal.delivery.domain.exception.ToolApiFailedException
import io.telos.portal.delivery.domain.model.AppName
import io.telos.portal.delivery.domain.model.CommitSha
import io.telos.portal.delivery.domain.model.DeliveryFixtures
import io.telos.portal.delivery.domain.model.DeliveryFixtures.SCOPE
import io.telos.portal.delivery.domain.model.DeliveryScope
import io.telos.portal.delivery.domain.model.DeliveryStatus
import io.telos.portal.delivery.domain.model.EnvironmentId
import io.telos.portal.delivery.domain.model.GitRepository
import io.telos.portal.delivery.domain.model.HealthStatus
import io.telos.portal.delivery.domain.model.SyncStatus
import io.telos.portal.delivery.domain.model.TenantId
import java.time.Clock
import java.time.ZoneOffset

/** 이벤트 → 앱 하나 즉시 조회. 대상은 이벤트 본문이 아니라 Job 경로·Application 이름에서 다시 계산한다 */
class RefreshDeliveryUseCaseTest :
    BehaviorSpec({
        val sha = CommitSha("1".repeat(40))
        val state =
            AppSyncState(
                SCOPE,
                GitRepository("o", "r"),
                CommitSha("9".repeat(40)),
                SyncStatus.SYNCED,
                HealthStatus.HEALTHY,
                false,
                DeliveryFixtures.at(1),
            )

        class FakeSync(
            private val states: List<AppSyncState> = listOf(state),
        ) : SyncStateOutPort {
            val asked = mutableListOf<Any>()

            override fun applications() = states

            override fun applications(
                tenant: TenantId,
                app: AppName,
            ): List<AppSyncState> = states.filter { it.scope.tenant == tenant && it.scope.app == app }.also { asked += "$tenant/$app" }

            override fun application(name: String): AppSyncState? = state.takeIf { name == "team-a-web-alpha" }.also { asked += name }

            override fun application(scope: DeliveryScope): AppSyncState? = state.takeIf { scope == SCOPE }.also { asked += scope }
        }

        fun useCase(
            sync: SyncStateOutPort,
            records: MemoryRecords,
            builds: FakeBuilds = FakeBuilds { listOf(PollFixtures.build(1, sha)) },
        ): RefreshDeliveryUseCase {
            val images = FakeImages { DeployedImage(sha, null) }
            val settings = PollSettings(EnvironmentId("alpha"))
            val recorder = DeliveryRecorder(records, Clock.fixed(DeliveryFixtures.at(2), ZoneOffset.UTC))
            return DeployEnvPolicy(settings).let {
                RefreshDeliveryUseCase(sync, DeliveryReconciler(builds, images, records, recorder, settings, it), settings, it)
            }
        }

        Given("Jenkins 이벤트") {
            val sync = FakeSync()
            val records = MemoryRecords()
            val refresh = useCase(sync, records)
            When("배포 브랜치 Job 이면") {
                val outcome = refresh.refresh(DeliveryEvent.CiJob("team-a/web/main"))
                Then("Job 경로의 팀·앱으로 환경들을 찾고, 그중 CI 자동 배포 환경을 조회한다") {
                    outcome shouldBe RefreshOutcome.REFRESHED
                    sync.asked shouldBe listOf<Any>("team-a/web")
                    records.status(sha) shouldBe DeliveryStatus.DEPLOYED
                }
            }
            When("배포 브랜치가 아니거나 없는 앱이면") {
                Then("조회하지 않고 IGNORED") {
                    refresh.refresh(DeliveryEvent.CiJob("team-a/web/feature-x")) shouldBe RefreshOutcome.IGNORED
                    refresh.refresh(DeliveryEvent.CiJob("team-a/other/main")) shouldBe RefreshOutcome.IGNORED
                }
            }
            When("Job 경로 형식이 틀리면") {
                Then("InvalidIdentifierException (400)") {
                    shouldThrow<InvalidIdentifierException> { refresh.refresh(DeliveryEvent.CiJob("team-a/web")) }
                    shouldThrow<InvalidIdentifierException> { refresh.refresh(DeliveryEvent.CiJob("Team_A/web/main")) }
                    shouldThrow<InvalidIdentifierException> { refresh.refresh(DeliveryEvent.CiJob("a/b/c/d")) }
                }
            }
        }

        Given("플랫폼 테넌트 앱이 Management(자동 배포, 라벨)와 alpha(라벨 false) 두 환경에 있다") {
            val mgmt =
                state.copy(
                    scope = DeliveryScope(TenantId("platform"), AppName("portal-web"), EnvironmentId("mgmt-kr1")),
                    deployEnv = true,
                )
            val alpha =
                state.copy(
                    scope = DeliveryScope(TenantId("platform"), AppName("portal-web"), EnvironmentId("alpha")),
                    deployEnv = false,
                )
            val records = MemoryRecords()
            val refresh = useCase(FakeSync(listOf(alpha, mgmt)), records)
            When("배포 브랜치 Job 이벤트가 오면") {
                val outcome = refresh.refresh(DeliveryEvent.CiJob("platform/portal-web/main"))
                Then("설정 기본값(alpha)이 아니라 라벨이 가리키는 Management 기록에 빌드가 쌓인다") {
                    outcome shouldBe RefreshOutcome.REFRESHED
                    records.status(sha, mgmt.scope) shouldBe DeliveryStatus.DEPLOYED
                    records.scopes() shouldBe setOf(mgmt.scope)
                }
            }
        }

        Given("라벨이 없고 기본값(alpha)이 아닌 환경에만 있는 앱") {
            val records = MemoryRecords()
            val other = state.copy(scope = DeliveryScope(TenantId("team-a"), AppName("web"), EnvironmentId("beta")))
            val refresh = useCase(FakeSync(listOf(other)), records)
            When("배포 브랜치 Job 이벤트가 오면") {
                Then("CI 배포 환경을 찾지 못해 IGNORED 이고 기록하지 않는다") {
                    refresh.refresh(DeliveryEvent.CiJob("team-a/web/main")) shouldBe RefreshOutcome.IGNORED
                    records.size() shouldBe 0
                }
            }
        }

        Given("Argo CD 이벤트") {
            val sync = FakeSync()
            val records = MemoryRecords()
            val refresh = useCase(sync, records)
            When("Application 이름이 오면") {
                Then("GitOps 도구에서 그 Application 을 찾아 라벨의 범위로 조회한다") {
                    refresh.refresh(DeliveryEvent.GitOpsApplication("team-a-web-alpha")) shouldBe RefreshOutcome.REFRESHED
                    refresh.refresh(DeliveryEvent.GitOpsApplication("argocd")) shouldBe RefreshOutcome.IGNORED
                }
            }
            When("이름 형식이 틀리면") {
                Then("InvalidIdentifierException (400)") {
                    shouldThrow<InvalidIdentifierException> { refresh.refresh(DeliveryEvent.GitOpsApplication("../x")) }
                }
            }
        }

        Given("이벤트 처리 중 도구 호출이 실패한다") {
            When("CI 빌드 조회가 실패하면") {
                val refresh =
                    useCase(
                        FakeSync(),
                        MemoryRecords(),
                        FakeBuilds { throw ToolApiException("GET", "/job/team-a/job/web/job/main/api/json", 503) },
                    )
                Then("역할 ci-engine 으로 ToolApiFailedException (기계 API 는 502, 500 이 아니다)") {
                    shouldThrow<ToolApiFailedException> { refresh.refresh(DeliveryEvent.CiJob("team-a/web/main")) }.message shouldBe
                        "ci-engine 호출에 실패했습니다 (HTTP 503)"
                }
            }
            When("GitOps 도구 조회가 실패하면") {
                val failing =
                    object : SyncStateOutPort {
                        override fun applications(): List<AppSyncState> = emptyList()

                        override fun application(name: String): AppSyncState? = throw ToolApiException("GET", "/api/v1/applications/x", 502)

                        override fun application(scope: DeliveryScope): AppSyncState? = null
                    }
                Then("역할 gitops-cd 로 ToolApiFailedException") {
                    shouldThrow<ToolApiFailedException> {
                        useCase(failing, MemoryRecords()).refresh(DeliveryEvent.GitOpsApplication("team-a-web-alpha"))
                    }.message shouldBe "gitops-cd 호출에 실패했습니다 (HTTP 502)"
                }
            }
        }
    })
