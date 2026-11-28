package io.telos.portal.delivery.application

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import io.telos.portal.common.http.ToolApiException
import io.telos.portal.delivery.application.port.inbound.rollback.RollbackCommand
import io.telos.portal.delivery.application.port.inbound.rollback.RollbackMode
import io.telos.portal.delivery.application.port.outbound.cd.AppSyncState
import io.telos.portal.delivery.application.port.outbound.cd.SyncStateOutPort
import io.telos.portal.delivery.application.service.RollbackUseCase
import io.telos.portal.delivery.application.service.support.DeployEnvPolicy
import io.telos.portal.delivery.application.service.support.PollSettings
import io.telos.portal.delivery.application.service.support.RollbackPlanner
import io.telos.portal.delivery.domain.exception.AppNotFoundException
import io.telos.portal.delivery.domain.exception.NoRollbackTargetException
import io.telos.portal.delivery.domain.exception.RollbackConflictException
import io.telos.portal.delivery.domain.exception.ToolApiFailedException
import io.telos.portal.delivery.domain.model.AppName
import io.telos.portal.delivery.domain.model.CommitSha
import io.telos.portal.delivery.domain.model.DeliveryFixtures
import io.telos.portal.delivery.domain.model.DeliveryKey
import io.telos.portal.delivery.domain.model.DeliveryRecord
import io.telos.portal.delivery.domain.model.DeliveryScope
import io.telos.portal.delivery.domain.model.EnvironmentId
import io.telos.portal.delivery.domain.model.GitOpsApplied
import io.telos.portal.delivery.domain.model.GitRepository
import io.telos.portal.delivery.domain.model.HealthStatus
import io.telos.portal.delivery.domain.model.SyncObserved
import io.telos.portal.delivery.domain.model.SyncStatus
import io.telos.portal.delivery.domain.model.TenantId
import java.time.Instant
import java.util.UUID

/** 롤백: 이전 배포의 값 파일을 되살린다. Alpha 는 커밋, 그 밖은 PR. 기록 저장소는 메모리, GitOps 포트는 가짜 */
class RollbackUseCaseTest :
    BehaviorSpec({
        val old = CommitSha("1".repeat(40))
        val current = CommitSha("2".repeat(40))
        val oldGitops = CommitSha("a".repeat(40))
        val curGitops = CommitSha("b".repeat(40))
        val repo = GitRepository("o", "telos-gitops-team-a")

        fun deployed(
            scope: DeliveryScope,
            sha: CommitSha,
            gitops: CommitSha,
            seen: Instant,
        ): DeliveryRecord =
            DeliveryRecord
                .open(UUID.randomUUID(), DeliveryKey(scope, sha), GitOpsApplied(gitops, seen), seen)!!
                .apply(SyncObserved(gitops, SyncStatus.SYNCED, HealthStatus.HEALTHY, false, seen.plusSeconds(60)), seen)!!

        fun setup(
            env: String,
            deployEnv: Boolean? = null,
            tenant: String = "team-a",
        ): Triple<RollbackUseCase, FakeImages, DeliveryScope> {
            val scope = DeliveryScope(TenantId(tenant), AppName("web"), EnvironmentId(env))
            val records = MemoryRecords()
            records.put(deployed(scope, old, oldGitops, DeliveryFixtures.at(0)))
            records.put(deployed(scope, current, curGitops, DeliveryFixtures.at(10)))
            val gitops = FakeImages { null }
            gitops.files[oldGitops] = "image:\n  digest: sha256:aa\ntrace:\n  sourceSha: ${old.value}\n"
            val sync =
                object : SyncStateOutPort {
                    override fun applications() = emptyList<AppSyncState>()

                    override fun application(name: String): AppSyncState? = null

                    override fun application(scope: DeliveryScope): AppSyncState? =
                        AppSyncState(
                            scope,
                            repo,
                            curGitops,
                            SyncStatus.SYNCED,
                            HealthStatus.HEALTHY,
                            false,
                            DeliveryFixtures.at(20),
                            deployEnv,
                        ).takeIf { scope.app.value == "web" }
                }
            return Triple(
                RollbackUseCase(sync, records, gitops, RollbackPlanner(), DeployEnvPolicy(PollSettings(EnvironmentId("alpha")))),
                gitops,
                scope,
            )
        }

        Given("Alpha 에 지금 배포와 이전 배포가 있다") {
            val (useCase, gitops, scope) = setup("alpha")
            When("대상 없이 롤백하면") {
                val result = useCase.rollback(RollbackCommand(scope, null, "dev\nInjected: x", "req12345abc"))
                Then("이전 배포가 처음 반영된 리비전의 값 파일을 기본 브랜치에 커밋한다") {
                    result.mode shouldBe RollbackMode.COMMIT
                    result.target shouldBe old
                    gitops.commits.single().first shouldContain old.value
                }
                Then("커밋 메시지에 요청 ID 와 사용자가 남고, 사용자 이름의 줄바꿈은 지운다") {
                    val message = gitops.commits.single().second
                    message shouldContain "req12345abc"
                    message shouldContain "dev_Injected__x"
                    message shouldNotContain "\nInjected"
                }
            }
        }

        Given("Beta 에 지금 배포와 이전 배포가 있다") {
            val (useCase, gitops, scope) = setup("beta")
            When("롤백하면") {
                val result = useCase.rollback(RollbackCommand(scope, old, "rm", "req00001"))
                Then("새 브랜치에 커밋하고 PR 을 만든다") {
                    result.mode shouldBe RollbackMode.PULL_REQUEST
                    result.pullRequestUrl shouldBe "https://github.com/o/r/pull/1"
                    gitops.proposals.single().first shouldBe "telos/rollback/beta/web-1111111-req0000"
                    gitops.commits.size shouldBe 0
                }
            }
        }

        Given("플랫폼 테넌트의 자동 배포 환경이 Management 다 (Application 라벨 deploy-env=true)") {
            val (useCase, gitops, scope) = setup("mgmt-kr1", deployEnv = true, tenant = "platform")
            When("롤백하면") {
                val result = useCase.rollback(RollbackCommand(scope, null, "op", "req00002"))
                Then("설정 기본값(alpha)과 달라도 기본 브랜치에 바로 커밋한다") {
                    result.mode shouldBe RollbackMode.COMMIT
                    gitops.commits.size shouldBe 1
                    gitops.proposals.size shouldBe 0
                }
            }
        }

        Given("라벨이 deploy-env=false 인 alpha 환경") {
            val (useCase, gitops, scope) = setup("alpha", deployEnv = false)
            When("롤백하면") {
                val result = useCase.rollback(RollbackCommand(scope, null, "dev", "req00003"))
                Then("라벨이 설정 기본값보다 먼저라 PR 이다") {
                    result.mode shouldBe RollbackMode.PULL_REQUEST
                    gitops.commits.size shouldBe 0
                }
            }
        }

        Given("되돌릴 수 없는 경우") {
            val (useCase, gitops, scope) = setup("alpha")
            When("지금 배포를 대상으로 지정하거나 이전 배포가 아닌 커밋을 지정하면") {
                Then("NoRollbackTargetException (409)") {
                    shouldThrow<NoRollbackTargetException> { useCase.rollback(RollbackCommand(scope, current, "dev", "r")) }
                    shouldThrow<NoRollbackTargetException> {
                        useCase.rollback(
                            RollbackCommand(scope, CommitSha("9".repeat(40)), "dev", "r"),
                        )
                    }
                }
            }
            When("이전 배포의 값 파일이 없으면") {
                gitops.files.clear()
                Then("NoRollbackTargetException (409)") {
                    shouldThrow<NoRollbackTargetException> { useCase.rollback(RollbackCommand(scope, null, "dev", "r")) }
                }
            }
            When("앱이 GitOps 도구에 없으면") {
                Then("AppNotFoundException (404)") {
                    shouldThrow<AppNotFoundException> {
                        useCase.rollback(
                            RollbackCommand(DeliveryScope(TenantId("team-a"), AppName("other"), EnvironmentId("alpha")), null, "dev", "r"),
                        )
                    }
                }
            }
        }

        Given("GitOps 저장소 쓰기가 실패한다") {
            val (useCase, gitops, scope) = setup("alpha")
            When("그사이 값 파일이 바뀌었으면(409)") {
                gitops.writeFailure = ToolApiException("PUT", "/repos/o/r/contents/x", 409)
                Then(
                    "RollbackConflictException",
                ) { shouldThrow<RollbackConflictException> { useCase.rollback(RollbackCommand(scope, null, "dev", "r")) } }
            }
            When("그 밖의 실패면") {
                gitops.writeFailure = ToolApiException("PUT", "/repos/o/r/contents/x", 503)
                Then("역할 이름 source-control 로 ToolApiFailedException") {
                    shouldThrow<ToolApiFailedException> { useCase.rollback(RollbackCommand(scope, null, "dev", "r")) }.message shouldBe
                        "source-control 호출에 실패했습니다 (HTTP 503)"
                }
            }
        }

        Given("GitOps 도구(Argo CD) 조회가 409 로 실패한다") {
            val (_, gitops, scope) = setup("alpha")
            val failing =
                object : SyncStateOutPort {
                    override fun applications() = emptyList<AppSyncState>()

                    override fun application(name: String): AppSyncState? = null

                    override fun application(scope: DeliveryScope): AppSyncState? =
                        throw ToolApiException("GET", "/api/v1/applications", 409)
                }
            val useCase =
                RollbackUseCase(failing, MemoryRecords(), gitops, RollbackPlanner(), DeployEnvPolicy(PollSettings(EnvironmentId("alpha"))))
            When("롤백하면") {
                Then("값 파일 충돌(409)이 아니라 역할 gitops-cd 의 ToolApiFailedException") {
                    shouldThrow<ToolApiFailedException> { useCase.rollback(RollbackCommand(scope, null, "dev", "r")) }.message shouldBe
                        "gitops-cd 호출에 실패했습니다 (HTTP 409)"
                }
            }
        }
    })
