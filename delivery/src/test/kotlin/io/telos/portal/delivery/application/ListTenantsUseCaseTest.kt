package io.telos.portal.delivery.application

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.telos.portal.common.http.ToolApiException
import io.telos.portal.delivery.application.port.inbound.platform.TenantList
import io.telos.portal.delivery.application.port.inbound.platform.TenantOverview
import io.telos.portal.delivery.application.port.inbound.platform.TenantRowState
import io.telos.portal.delivery.application.port.outbound.catalog.CatalogTenant
import io.telos.portal.delivery.application.port.outbound.cd.AppSyncState
import io.telos.portal.delivery.application.port.outbound.cd.BuildAreaOutPort
import io.telos.portal.delivery.application.port.outbound.cd.BuildAreaState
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

/**
 * 운영 > 테넌트 목록 (5-5 P5g, 계획 portal-tenant-registration TR-D7): 카탈로그 main 테넌트 파일 ∪ 열린 등록 PR ∪ 테넌트 프로젝트,
 * 앱 수(환경과 상관없이 앱 이름 기준), 행 상태. 카탈로그를 못 읽으면 프로젝트 행만 준다
 */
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

        val ready = mutableSetOf(a, b)
        val buildAreas =
            object : BuildAreaOutPort {
                override fun buildArea(tenant: TenantId) = if (tenant in ready) BuildAreaState.READY else BuildAreaState.PROGRESSING
            }

        fun useCase(catalog: CatalogFakes.FakeCatalog = CatalogFakes.FakeCatalog().apply { installed = false }) =
            ListTenantsUseCase(projects, apps, catalog, buildAreas)

        Given("카탈로그를 읽을 수 없고(포털 App 미설치) 테넌트 프로젝트 둘과 앱이 있다") {
            When("목록을 읽으면") {
                Then("예전처럼 프로젝트 행만 팀마다 저장소·환경·앱 수로 주고(같은 앱의 환경은 한 번만 센다) 카탈로그 읽기 불가를 알린다") {
                    failing = false
                    useCase().tenants() shouldBe
                        TenantList(
                            listOf(
                                TenantOverview(a, GitRepository("o", "ga"), listOf(alpha, beta), 2, TenantRowState.READY, null),
                                TenantOverview(b, GitRepository("o", "gb"), emptyList(), 0, TenantRowState.READY, null),
                            ),
                            catalogAvailable = false,
                        )
                }
            }
            When("GitOps 도구 호출이 실패하면") {
                Then("역할 이름과 HTTP 상태만 담은 도구 실패다") {
                    failing = true
                    val e = shouldThrow<ToolApiFailedException> { useCase().tenants() }
                    e.message!! shouldContain "gitops-cd"
                    e.message!! shouldContain "500"
                    failing = false
                }
            }
        }

        Given("카탈로그 main 에 platform·team-a·team-c(준비 중)·team-n(저장소 없음), 열린 등록 PR team-new·team-a") {
            val c = TenantId("team-c")
            val n = TenantId("team-n")
            val fresh = TenantId("team-new")
            val catalog =
                CatalogFakes.FakeCatalog().apply {
                    files["platform"] = CatalogTenant(TenantId("platform"), GitRepository("o", "telos-gitops-platform"), listOf("mgmt"))
                    files["team-a"] = CatalogTenant(a, GitRepository("o", "ga"), null)
                    files["team-c"] = CatalogTenant(c, GitRepository("o", "telos-gitops-team-c"), null)
                    files["team-n"] = CatalogTenant(n, null, null)
                    proposals += CatalogFakes.pr("team-new", 12)
                    // 병합 직후 남은 열린 PR 처럼 카탈로그에 이미 있는 팀의 PR 은 등록 중으로 보지 않는다
                    proposals += CatalogFakes.pr("team-a", 3)
                }
            ready += n
            ready += TenantId("platform")
            When("목록을 읽으면") {
                val list = useCase(catalog).tenants()
                Then("셋을 합쳐 팀 ID 순으로 주고 행 상태를 판정한다") {
                    list.catalogAvailable shouldBe true
                    list.items.map { it.tenant.value to it.state } shouldBe
                        listOf(
                            "platform" to TenantRowState.PREPARING,
                            "team-a" to TenantRowState.READY,
                            "team-b" to TenantRowState.READY,
                            "team-c" to TenantRowState.PREPARING,
                            "team-n" to TenantRowState.READY,
                            "team-new" to TenantRowState.REGISTERING,
                        )
                    val registering = list.items.single { it.tenant == fresh }
                    registering.pullRequestUrl shouldBe "https://github.com/alanhakhyeonsong/telos-gitops/pull/12"
                    registering.gitopsRepository shouldBe null
                    list.items.single { it.tenant == c }.gitopsRepository shouldBe GitRepository("o", "telos-gitops-team-c")
                    list.items.single { it.tenant == n }.gitopsRepository shouldBe null
                    list.items.single { it.tenant == a }.pullRequestUrl shouldBe null
                }
            }
            When("GitHub 호출이 실패하면") {
                Then("목록은 실패하지 않고 프로젝트 행만 준다") {
                    catalog.failure = 502
                    val list = useCase(catalog).tenants()
                    list.catalogAvailable shouldBe false
                    list.items.map { it.tenant } shouldBe listOf(a, b)
                }
            }
        }
    })
