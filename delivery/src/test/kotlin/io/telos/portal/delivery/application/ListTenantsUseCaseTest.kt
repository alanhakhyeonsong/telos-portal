package io.telos.portal.delivery.application

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.telos.portal.common.http.ToolApiException
import io.telos.portal.delivery.application.port.inbound.platform.TenantOverview
import io.telos.portal.delivery.application.port.outbound.cd.AppSyncState
import io.telos.portal.delivery.application.port.outbound.cd.SyncStateOutPort
import io.telos.portal.delivery.application.port.outbound.cd.TenantProject
import io.telos.portal.delivery.application.port.outbound.cd.TenantProjectOutPort
import io.telos.portal.delivery.application.service.ListTenantsUseCase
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

/** 운영 > 테넌트 목록 (5-5 P5g): 테넌트 프로젝트 + 앱 수(환경과 상관없이 앱 이름 기준) */
class ListTenantsUseCaseTest :
    BehaviorSpec({
        val a = TenantId("team-a")
        val b = TenantId("team-b")
        val alpha = EnvironmentId("alpha")
        val beta = EnvironmentId("beta")
        var failing = false

        val projects =
            object : TenantProjectOutPort {
                override fun project(tenant: TenantId): TenantProject? = null

                override fun projects(): Map<TenantId, TenantProject> {
                    if (failing) throw ToolApiException("GET", "/api/v1/projects", 500)
                    return mapOf(
                        a to TenantProject(GitRepository("o", "ga"), listOf(alpha, beta)),
                        b to TenantProject(GitRepository("o", "gb"), emptyList()),
                    )
                }
            }

        fun state(
            tenant: TenantId,
            app: String,
            env: EnvironmentId,
        ) = AppSyncState(
            DeliveryScope(tenant, AppName(app), env),
            GitRepository("o", "g"),
            CommitSha("c".repeat(40)),
            SyncStatus.SYNCED,
            HealthStatus.HEALTHY,
            false,
            DeliveryFixtures.at(0),
        )

        val apps =
            object : SyncStateOutPort {
                override fun applications() =
                    listOf(
                        state(a, "web", alpha),
                        state(a, "web", beta),
                        state(a, "api", alpha),
                        // 테넌트 프로젝트가 없는 팀의 앱은 목록에 없다
                        state(TenantId("team-x"), "web", alpha),
                    )

                override fun application(name: String): AppSyncState? = null

                override fun application(scope: DeliveryScope): AppSyncState? = null
            }

        val useCase = ListTenantsUseCase(projects, apps)

        Given("테넌트 프로젝트 둘과 앱") {
            When("목록을 읽으면") {
                Then("팀마다 저장소·환경·앱 수를 준다(같은 앱의 환경은 한 번만 센다)") {
                    failing = false
                    useCase.tenants() shouldBe
                        listOf(
                            TenantOverview(a, GitRepository("o", "ga"), listOf(alpha, beta), 2),
                            TenantOverview(b, GitRepository("o", "gb"), emptyList(), 0),
                        )
                }
            }
            When("GitOps 도구 호출이 실패하면") {
                Then("역할 이름과 HTTP 상태만 담은 도구 실패다") {
                    failing = true
                    val e = shouldThrow<ToolApiFailedException> { useCase.tenants() }
                    e.message!! shouldContain "gitops-cd"
                    e.message!! shouldContain "500"
                }
            }
        }
    })
