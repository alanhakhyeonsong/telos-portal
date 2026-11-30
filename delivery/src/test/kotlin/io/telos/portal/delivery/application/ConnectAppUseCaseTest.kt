package io.telos.portal.delivery.application

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.maps.shouldContainKey
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import io.telos.portal.common.http.ToolApiException
import io.telos.portal.delivery.application.port.inbound.connect.ConnectCommand
import io.telos.portal.delivery.application.port.inbound.connect.ConnectionState
import io.telos.portal.delivery.application.port.outbound.cd.AppSyncState
import io.telos.portal.delivery.application.port.outbound.cd.SyncStateOutPort
import io.telos.portal.delivery.application.port.outbound.cd.TenantProject
import io.telos.portal.delivery.application.port.outbound.cd.TenantProjectOutPort
import io.telos.portal.delivery.application.port.outbound.scm.AppDefinitionOutPort
import io.telos.portal.delivery.application.port.outbound.scm.Proposal
import io.telos.portal.delivery.application.port.outbound.scm.StrategyFile
import io.telos.portal.delivery.application.service.ConnectAppUseCase
import io.telos.portal.delivery.application.service.support.ConnectSettings
import io.telos.portal.delivery.domain.exception.AppAlreadyConnectedException
import io.telos.portal.delivery.domain.exception.ConnectInProgressException
import io.telos.portal.delivery.domain.exception.ConnectRequestInvalidException
import io.telos.portal.delivery.domain.exception.ConnectionNotFoundException
import io.telos.portal.delivery.domain.exception.GitOpsRepositoryMissingException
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
import io.telos.portal.delivery.domain.model.WorkloadType

/** 저장소 연결: 팀 프로젝트의 저장소·환경으로 PR 을 열고, PR·앱 정의·GitOps 앱·CI Job 으로 상태를 계산한다. 도구 포트는 가짜 */
class ConnectAppUseCaseTest :
    BehaviorSpec({
        val team = TenantId("team-a")
        val repo = GitRepository("o", "telos-gitops-team-a")
        val alpha = EnvironmentId("alpha")
        val beta = EnvironmentId("beta")

        class FakeDefinitions : AppDefinitionOutPort {
            val defined = mutableSetOf<AppName>()
            val prs = mutableMapOf<String, List<Proposal>>()
            val branches = mutableSetOf<String>()
            val proposed = mutableListOf<Triple<String, Map<String, String>, String>>()
            var failure: Int? = null

            override fun appDefined(
                repository: GitRepository,
                app: AppName,
            ) = app in defined

            override fun proposals(
                repository: GitRepository,
                branch: String,
            ) = prs[branch].orEmpty()

            override fun deleteBranch(
                repository: GitRepository,
                branch: String,
            ) = branches.remove(branch)

            override fun propose(
                repository: GitRepository,
                branch: String,
                files: Map<String, String>,
                title: String,
                body: String,
            ): String {
                failure?.let { throw ToolApiException("POST", "/repos/o/r/git/refs", it) }
                branches += branch
                proposed += Triple(branch, files, body)
                return "https://github.com/o/r/pull/${proposed.size}"
            }

            // 저장소 연결은 전략 파일을 쓰지 않는다
            override fun chartVersion(
                repository: GitRepository,
                app: AppName,
            ): String? = null

            override fun workloadType(
                repository: GitRepository,
                app: AppName,
            ): String? = null

            override fun strategyFile(
                repository: GitRepository,
                app: AppName,
                ref: String,
            ): StrategyFile? = null

            override fun commitStrategyFile(
                repository: GitRepository,
                app: AppName,
                content: String,
                message: String,
            ): CommitSha = error("저장소 연결은 전략 파일을 커밋하지 않는다")
        }

        val projects =
            object : TenantProjectOutPort {
                override fun project(tenant: TenantId) = TenantProject(repo, listOf(alpha, beta)).takeIf { tenant == team }

                override fun projects() = mapOf(team to TenantProject(repo, listOf(alpha, beta)))
            }

        fun apps(envs: List<EnvironmentId> = emptyList()) =
            object : SyncStateOutPort {
                override fun applications() =
                    envs.map {
                        AppSyncState(
                            DeliveryScope(team, AppName("web"), it),
                            repo,
                            CommitSha("b".repeat(40)),
                            SyncStatus.OUT_OF_SYNC,
                            HealthStatus.MISSING,
                            false,
                            DeliveryFixtures.at(0),
                        )
                    }

                override fun application(name: String): AppSyncState? = null

                override fun application(scope: DeliveryScope): AppSyncState? = null
            }

        fun command(
            app: String = "web",
            envs: List<EnvironmentId> = emptyList(),
            tenant: TenantId = team,
            user: String = "admin",
        ) = ConnectCommand(
            tenant,
            AppName(app),
            GitRepository("o", "web-src"),
            envs,
            WorkloadType.SERVICE,
            8080,
            true,
            user,
            "0123456789abcdef",
        )

        Given("팀 프로젝트에 저장소와 환경 alpha, beta 가 있다") {
            val defs = FakeDefinitions()
            val builds = FakeBuilds { emptyList() }.apply { jobs = { false } }
            val useCase = ConnectAppUseCase(projects, defs, apps(), builds, ConnectSettings("0.1.0"))

            When("환경 없이 연결을 요청하면") {
                val result = useCase.connect(command(user = "evil\nname"))
                Then("첫 환경으로 앱 정의 PR 을 telos/connect/<app> 브랜치에 연다") {
                    result.branch shouldBe "telos/connect/web"
                    result.pullRequestUrl shouldBe "https://github.com/o/r/pull/1"
                    val (_, files, body) = defs.proposed.single()
                    files.keys.toList() shouldContainExactly
                        listOf("apps/web/app.yaml", "apps/web/values.yaml", "apps/web/envs/alpha/values.yaml")
                    files.getValue("apps/web/app.yaml") shouldContain "  - clusterId: alpha\n"
                    files.getValue("apps/web/app.yaml") shouldContain "  repo: git@github.com:o/web-src.git\n"
                    files.getValue("apps/web/app.yaml") shouldContain "  version: 0.1.0\n"
                    files.getValue("apps/web/app.yaml") shouldContain "  - team-a\n"
                    files.getValue("apps/web/values.yaml") shouldContain "  enabled: true\n"
                    body shouldContain "요청 0123456789abcdef, 사용자 evil_name."
                    body shouldNotContain "evil\n"
                }
            }

            When("연결 PR 이 열려 있으면") {
                defs.prs["telos/connect/api"] = listOf(Proposal("https://github.com/o/r/pull/9", open = true, merged = false))
                Then("409 CONNECT_IN_PROGRESS 이고 상태는 PULL_REQUEST_OPEN 이다") {
                    shouldThrow<ConnectInProgressException> { useCase.connect(command("api")) }
                    val status = useCase.connection(team, AppName("api"))
                    status.state shouldBe ConnectionState.PULL_REQUEST_OPEN
                    status.pullRequestUrl shouldBe "https://github.com/o/r/pull/9"
                }
            }

            When("닫힌 PR 의 브랜치가 남아 있으면") {
                defs.prs["telos/connect/old"] = listOf(Proposal("https://github.com/o/r/pull/7", open = false, merged = false))
                defs.branches += "telos/connect/old"
                Then("상태는 PULL_REQUEST_CLOSED 이고, 다시 요청하면 브랜치를 지우고 새로 연다") {
                    useCase.connection(team, AppName("old")).state shouldBe ConnectionState.PULL_REQUEST_CLOSED
                    useCase.connect(command("old", listOf(beta, alpha)))
                    val (branch, files, _) = defs.proposed.last()
                    branch shouldBe "telos/connect/old"
                    files shouldContainKey "apps/old/envs/beta/values.yaml"
                    files.getValue("apps/old/app.yaml") shouldContain "  - clusterId: beta\n  - clusterId: alpha\n"
                }
            }

            When("앱이 이미 있거나 팀에 없는 환경, 형식 밖 값이면") {
                defs.defined += AppName("dup")
                Then("409·400 으로 거부한다") {
                    shouldThrow<AppAlreadyConnectedException> { useCase.connect(command("dup")) }
                    shouldThrow<ConnectRequestInvalidException> { useCase.connect(command("x", listOf(EnvironmentId("prod")))) }
                    shouldThrow<ConnectRequestInvalidException> { useCase.connect(command("x", listOf(alpha, alpha))) }
                    shouldThrow<ConnectRequestInvalidException> { useCase.connect(command("a".repeat(41))) }
                    shouldThrow<GitOpsRepositoryMissingException> { useCase.connect(command(tenant = TenantId("team-z"))) }
                }
            }

            When("GitHub 가 실패하면") {
                defs.failure = 500
                Then("역할 이름으로 502, 브랜치 경합(422)은 409 다") {
                    shouldThrow<ToolApiFailedException> { useCase.connect(command("f")) }.message shouldContain "source-control"
                    defs.failure = 422
                    shouldThrow<ConnectInProgressException> { useCase.connect(command("f")) }
                }
            }
        }

        Given("앱 정의가 main 에 있다") {
            val defs = FakeDefinitions().apply { defined += AppName("web") }
            defs.prs["telos/connect/web"] = listOf(Proposal("https://github.com/o/r/pull/3", open = false, merged = true))
            val builds = FakeBuilds { emptyList() }

            When("CI Job 이 아직 없으면") {
                builds.jobs = { false }
                val status =
                    ConnectAppUseCase(
                        projects,
                        defs,
                        apps(listOf(alpha)),
                        builds,
                        ConnectSettings("0.1.0"),
                    ).connection(team, AppName("web"))
                Then("WAITING_RECONCILE 이고 GitOps 도구 환경을 보여 준다") {
                    status.state shouldBe ConnectionState.WAITING_RECONCILE
                    status.environments shouldBe listOf(alpha)
                    status.pullRequestUrl shouldBe "https://github.com/o/r/pull/3"
                }
            }

            When("CI Job 이 있으면") {
                builds.jobs = { true }
                Then("READY 다") {
                    ConnectAppUseCase(projects, defs, apps(listOf(alpha)), builds, ConnectSettings("0.1.0"))
                        .connection(team, AppName("web"))
                        .state shouldBe ConnectionState.READY
                }
            }

            When("연결 요청도 앱도 없으면") {
                Then("404 다") {
                    shouldThrow<ConnectionNotFoundException> {
                        ConnectAppUseCase(projects, defs, apps(), builds, ConnectSettings("0.1.0")).connection(team, AppName("none"))
                    }
                }
            }
        }

        Given("앱 정의는 있고 CI 도구가 422 로 실패한다") {
            val defs = FakeDefinitions().apply { defined += AppName("web") }
            val builds = FakeBuilds { emptyList() }.apply { jobs = { throw ToolApiException("GET", "/job/team-a/job/web/api/json", 422) } }
            When("연결 상태를 보면") {
                Then("연결 진행 중(409)이 아니라 역할 ci-engine 의 ToolApiFailedException") {
                    shouldThrow<ToolApiFailedException> {
                        ConnectAppUseCase(projects, defs, apps(), builds, ConnectSettings("0.1.0")).connection(team, AppName("web"))
                    }.message shouldBe "ci-engine 호출에 실패했습니다 (HTTP 422)"
                }
            }
        }
    })
