package io.telos.portal.delivery.application

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import io.telos.portal.common.http.ToolApiException
import io.telos.portal.delivery.application.port.inbound.app.AppKey
import io.telos.portal.delivery.application.port.inbound.app.ListAppsQuery
import io.telos.portal.delivery.application.port.outbound.cd.AppSyncState
import io.telos.portal.delivery.application.port.outbound.cd.SyncStateOutPort
import io.telos.portal.delivery.application.service.ListAppsUseCase
import io.telos.portal.delivery.application.service.support.DeployEnvPolicy
import io.telos.portal.delivery.application.service.support.PollSettings
import io.telos.portal.delivery.domain.exception.ToolApiFailedException
import io.telos.portal.delivery.domain.model.AppName
import io.telos.portal.delivery.domain.model.CommitSha
import io.telos.portal.delivery.domain.model.DeliveryFixtures
import io.telos.portal.delivery.domain.model.DeliveryScope
import io.telos.portal.delivery.domain.model.EnvironmentId
import io.telos.portal.delivery.domain.model.GitRepository
import io.telos.portal.delivery.domain.model.HealthStatus
import io.telos.portal.delivery.domain.model.SyncStatus
import io.telos.portal.delivery.domain.model.TenantId

/** 앱 목록: 팀 범위, 환경별 인가 판정(visible), 팀·앱 이름 순 쪽 나누기 */
class ListAppsUseCaseTest :
    BehaviorSpec({
        fun state(
            tenant: String,
            app: String,
            env: String,
            revision: CommitSha? = CommitSha("9".repeat(40)),
        ) = AppSyncState(
            DeliveryScope(TenantId(tenant), AppName(app), EnvironmentId(env)),
            GitRepository("o", "telos-gitops-$tenant"),
            revision,
            SyncStatus.SYNCED,
            HealthStatus.HEALTHY,
            false,
            DeliveryFixtures.T0,
        )

        val sync =
            object : SyncStateOutPort {
                override fun applications() =
                    listOf(
                        state("team-a", "web", "prod"),
                        state("team-a", "web", "alpha"),
                        state("team-a", "api", "alpha"),
                        state("team-a", "hidden", "alpha"),
                        state("team-b", "api", "alpha"),
                        state("team-c", "gopher-api", "alpha", revision = null),
                    )

                override fun application(name: String): AppSyncState? = null

                override fun application(scope: DeliveryScope): AppSyncState? = null
            }
        val useCase = ListAppsUseCase(sync, DeployEnvPolicy(PollSettings(EnvironmentId("alpha"))))
        val teamA = setOf(TenantId("team-a"))

        Given("team-a 사용자이고 hidden 앱은 읽을 수 없다") {
            val asked = mutableListOf<DeliveryScope>()
            val visible = { s: DeliveryScope ->
                asked += s
                s.app.value != "hidden"
            }

            When("첫 쪽을 2개씩 읽으면") {
                val page = useCase.list(ListAppsQuery(teamA, visible, 2, null))
                Then("자기 팀 앱만 이름 순으로, 환경은 이름 순으로 준다") {
                    page.items.map { it.key.app.value } shouldBe listOf("api", "web")
                    page.items[1].environments.map { it.environment.value } shouldBe listOf("alpha", "prod")
                    // 라벨이 없는 Application 은 설정 기본값(alpha)만 자동 배포 환경이다
                    page.items[1].environments.map { it.deployEnv } shouldBe listOf(true, false)
                    page.next.shouldBeNull()
                    asked.none { it.tenant.value == "team-b" } shouldBe true
                }
            }

            When("1개씩 읽으면") {
                val first = useCase.list(ListAppsQuery(teamA, visible, 1, null))
                val second = useCase.list(ListAppsQuery(teamA, visible, 1, first.next))
                Then("다음 쪽 커서로 이어지고, 보이는 환경이 없는 앱은 빠진다") {
                    first.items.single().key shouldBe AppKey(TenantId("team-a"), AppName("api"))
                    first.next shouldBe AppKey(TenantId("team-a"), AppName("api"))
                    second.items
                        .single()
                        .key.app.value shouldBe "web"
                    second.next.shouldBeNull()
                }
            }
        }

        Given("team-c 앱은 첫 빌드 전이라 동기화 리비전이 없다") {
            When("읽으면") {
                val page = useCase.list(ListAppsQuery(setOf(TenantId("team-c")), { true }, 20, null))
                Then("목록에서 빼지 않고 배포 전으로 표시한다") {
                    val env =
                        page.items
                            .single()
                            .environments
                            .single()
                    env.environment.value shouldBe "alpha"
                    env.awaitingFirstDeploy shouldBe true
                }
            }
            When("리비전이 있는 앱(대조군)을 읽으면") {
                val page = useCase.list(ListAppsQuery(teamA, { true }, 20, null))
                Then("배포 전이 아니다") {
                    page.items.flatMap { it.environments }.none { it.awaitingFirstDeploy } shouldBe true
                }
            }
        }

        Given("플랫폼 역할 사용자(모든 팀)인데 팀 앱 읽기 권한이 없다") {
            When("읽으면") {
                val page = useCase.list(ListAppsQuery(null, { false }, 20, null))
                Then("빈 목록이다 (보이는 것은 정책이 정한다)") {
                    page.items shouldBe emptyList()
                    page.next.shouldBeNull()
                }
            }
        }

        Given("GitOps 도구 조회가 실패한다") {
            val failing =
                object : SyncStateOutPort {
                    override fun applications(): List<AppSyncState> = throw ToolApiException("GET", "/api/v1/applications", 503)

                    override fun application(name: String): AppSyncState? = null

                    override fun application(scope: DeliveryScope): AppSyncState? = null
                }
            When("앱 목록을 부르면") {
                Then("역할 gitops-cd 로 ToolApiFailedException (502, 500 이 아니다)") {
                    shouldThrow<ToolApiFailedException> {
                        ListAppsUseCase(failing, DeployEnvPolicy(PollSettings(EnvironmentId("alpha"))))
                            .list(ListAppsQuery(teamA, { true }, 20, null))
                    }.message shouldBe "gitops-cd 호출에 실패했습니다 (HTTP 503)"
                }
            }
        }
    })
