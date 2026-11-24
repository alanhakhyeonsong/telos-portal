package io.telos.portal.delivery.application

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.shouldBe
import io.telos.portal.delivery.application.port.inbound.refresh.DeliveryEvent
import io.telos.portal.delivery.application.port.inbound.refresh.RefreshOutcome
import io.telos.portal.delivery.application.port.outbound.cd.AppSyncState
import io.telos.portal.delivery.application.port.outbound.cd.SyncStateOutPort
import io.telos.portal.delivery.application.port.outbound.scm.DeployedImage
import io.telos.portal.delivery.application.service.RefreshDeliveryUseCase
import io.telos.portal.delivery.application.service.support.DeliveryReconciler
import io.telos.portal.delivery.application.service.support.DeliveryRecorder
import io.telos.portal.delivery.application.service.support.PollSettings
import io.telos.portal.delivery.domain.exception.InvalidIdentifierException
import io.telos.portal.delivery.domain.model.CommitSha
import io.telos.portal.delivery.domain.model.DeliveryFixtures
import io.telos.portal.delivery.domain.model.DeliveryFixtures.SCOPE
import io.telos.portal.delivery.domain.model.DeliveryScope
import io.telos.portal.delivery.domain.model.DeliveryStatus
import io.telos.portal.delivery.domain.model.EnvironmentId
import io.telos.portal.delivery.domain.model.GitRepository
import io.telos.portal.delivery.domain.model.HealthStatus
import io.telos.portal.delivery.domain.model.SyncStatus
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

        class FakeSync : SyncStateOutPort {
            val asked = mutableListOf<Any>()

            override fun applications() = listOf(state)

            override fun application(name: String): AppSyncState? = state.takeIf { name == "team-a-web-alpha" }.also { asked += name }

            override fun application(scope: DeliveryScope): AppSyncState? = state.takeIf { scope == SCOPE }.also { asked += scope }
        }

        fun useCase(
            sync: SyncStateOutPort,
            records: MemoryRecords,
        ): RefreshDeliveryUseCase {
            val builds = FakeBuilds { listOf(PollFixtures.build(1, sha)) }
            val images = FakeImages { DeployedImage(sha, null) }
            val settings = PollSettings(EnvironmentId("alpha"))
            val recorder = DeliveryRecorder(records, Clock.fixed(DeliveryFixtures.at(2), ZoneOffset.UTC))
            return RefreshDeliveryUseCase(sync, DeliveryReconciler(builds, images, records, recorder, settings), settings)
        }

        Given("Jenkins 이벤트") {
            val sync = FakeSync()
            val records = MemoryRecords()
            val refresh = useCase(sync, records)
            When("배포 브랜치 Job 이면") {
                val outcome = refresh.refresh(DeliveryEvent.CiJob("team-a/web/main"))
                Then("Job 경로의 팀·앱과 CI 자동 배포 환경으로 앱을 찾아 조회한다") {
                    outcome shouldBe RefreshOutcome.REFRESHED
                    sync.asked shouldBe listOf<Any>(SCOPE)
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
    })
