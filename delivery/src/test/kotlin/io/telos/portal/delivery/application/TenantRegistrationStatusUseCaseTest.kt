package io.telos.portal.delivery.application

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.collections.shouldNotContain
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.telos.portal.delivery.application.CatalogFakes.FakeCatalog
import io.telos.portal.delivery.application.port.inbound.platform.NextActionKind
import io.telos.portal.delivery.application.port.inbound.platform.PullRequestState
import io.telos.portal.delivery.application.port.inbound.platform.RegistrationState
import io.telos.portal.delivery.application.port.inbound.platform.RegistrationStatus
import io.telos.portal.delivery.application.port.inbound.platform.RegistrationStepKey
import io.telos.portal.delivery.application.port.inbound.platform.StepStatus
import io.telos.portal.delivery.application.port.outbound.catalog.CatalogTenant
import io.telos.portal.delivery.application.port.outbound.cd.BuildAreaOutPort
import io.telos.portal.delivery.application.port.outbound.cd.BuildAreaState
import io.telos.portal.delivery.application.port.outbound.cd.TenantProject
import io.telos.portal.delivery.application.port.outbound.cd.TenantProjectOutPort
import io.telos.portal.delivery.application.port.outbound.reconcile.ReconcilePreview
import io.telos.portal.delivery.application.port.outbound.reconcile.ReconcilePreviewFailure
import io.telos.portal.delivery.application.port.outbound.reconcile.TenantReconcilePreviewOutPort
import io.telos.portal.delivery.application.port.outbound.scm.RepositoryAccessOutPort
import io.telos.portal.delivery.application.service.TenantRegistrationStatusUseCase
import io.telos.portal.delivery.application.service.support.RegistrationJudge
import io.telos.portal.delivery.domain.exception.CatalogWriteUnavailableException
import io.telos.portal.delivery.domain.exception.TenantNotFoundException
import io.telos.portal.delivery.domain.model.GitRepository
import io.telos.portal.delivery.domain.model.TenantId
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

/**
 * 등록 상태 판정표 (계획 API 계약 "단계 판정 원본"). 단계마다 원본 가짜를 바꿔 상태를 보고,
 * 앞 단계가 끝나지 않으면 뒤 단계 원본을 읽지 않는지(호출 기록) 본다
 */
class TenantRegistrationStatusUseCaseTest :
    BehaviorSpec({
        val team = TenantId("team-order")
        val branch = "portal/register-tenant-team-order"
        val repo = GitRepository("alanhakhyeonsong", "telos-gitops-team-order")
        val withRepo = CatalogTenant(team, repo, listOf("alpha-kr1"))
        val withoutRepo = CatalogTenant(team, null, null)

        class World {
            val calls = mutableListOf<String>()
            val catalog = FakeCatalog()
            var build = BuildAreaState.READY
            var project = true
            var installed = true
            var provisioner = true
            var preview = ReconcilePreview(false, null)
            var previewError: RuntimeException? = null
            var now: Instant = Instant.parse("2026-11-28T00:00:00Z")

            val useCase by lazy {
                TenantRegistrationStatusUseCase(
                    catalog,
                    object : BuildAreaOutPort {
                        override fun buildArea(tenant: TenantId): BuildAreaState {
                            calls += "buildArea"
                            return build
                        }
                    },
                    object : TenantProjectOutPort {
                        override fun project(tenant: TenantId): TenantProject? {
                            calls += "project"
                            return if (project) TenantProject(repo, emptyList()) else null
                        }

                        override fun projects() = emptyMap<TenantId, TenantProject>()
                    },
                    object : RepositoryAccessOutPort {
                        override fun portalAppInstalled(repository: GitRepository): Boolean {
                            calls += "installed"
                            return installed
                        }
                    },
                    object : TenantReconcilePreviewOutPort {
                        override fun available() = provisioner

                        override fun preview(tenant: TenantId): ReconcilePreview {
                            calls += "preview"
                            previewError?.let { throw it }
                            return preview
                        }
                    },
                    RegistrationJudge(CatalogFakes.settings),
                    object : Clock() {
                        override fun instant() = now

                        override fun getZone() = ZoneOffset.UTC

                        override fun withZone(zone: java.time.ZoneId?) = this
                    },
                )
            }

            fun merged(spec: CatalogTenant = withRepo) {
                catalog.files[team.value] = spec
                catalog.proposals += CatalogFakes.pr(team.value, 12, open = false, merged = true)
                catalog.admins[null] = listOf("kim")
            }

            fun status(): RegistrationStatus = useCase.status(team)
        }

        fun RegistrationStatus.step(key: RegistrationStepKey) = steps.single { it.key == key }

        fun RegistrationStatus.statuses() = steps.map { it.status }

        Given("등록 PR 이 열려 있다") {
            val w =
                World().apply {
                    catalog.proposals += CatalogFakes.pr(team.value, 12)
                    catalog.branchFiles[branch] = withRepo
                    catalog.admins[branch] = listOf("kim", "lee")
                }
            val s = w.status()
            Then("CATALOG_PR 은 리뷰·병합 링크, 뒤 단계는 PENDING 이고 Argo CD·GitHub 저장소·드라이런을 읽지 않는다") {
                s.state shouldBe RegistrationState.REGISTERING
                s.pullRequest!!.state shouldBe PullRequestState.OPEN
                s.statuses() shouldBe
                    listOf(
                        StepStatus.ACTION_REQUIRED,
                        StepStatus.PENDING,
                        StepStatus.PENDING,
                        StepStatus.PENDING,
                        StepStatus.PENDING,
                        StepStatus.MANUAL,
                    )
                s
                    .step(RegistrationStepKey.CATALOG_PR)
                    .actions
                    .single()
                    .href shouldBe
                    "https://github.com/alanhakhyeonsong/telos-gitops/pull/12"
                w.calls shouldBe emptyList()
            }
            Then("저장소 수동 항목과 team-admin 안내는 PENDING 이어도 보인다(PR 브랜치 파일 기준)") {
                val repoStep = s.step(RegistrationStepKey.GITOPS_REPOSITORY)
                repoStep.actions.map { it.kind } shouldBe
                    listOf(NextActionKind.MANUAL, NextActionKind.LINK, NextActionKind.LINK)
                // main 보호는 안내하지 않는다(CI 게시·Alpha 롤백이 main 에 바로 커밋한다. 2026-11-28 실측에서 발견한 결함의 회귀 시험)
                repoStep.actions.none { it.label.contains("보호") } shouldBe true
                repoStep.actions[0].label shouldContain "telos-gitops-team-order"
                repoStep.actions[1].href shouldBe "https://github.com/apps/telos-provisioner-nhncloud/installations/new"
                repoStep.actions[2].href shouldBe "https://github.com/apps/telos-portal-nhncloud/installations/new"
                s.step(RegistrationStepKey.TEAM_ADMINS).actions.map { it.label } shouldBe
                    listOf("Keycloak 그룹 tenant-team-order 에 kim 추가", "Keycloak 그룹 tenant-team-order 에 lee 추가")
                w.catalog.calls shouldNotContain "teamAdmins:main"
            }
        }

        Given("등록 PR 이 병합되지 않고 닫혔다") {
            val w = World().apply { catalog.proposals += CatalogFakes.pr(team.value, 12, open = false) }
            Then("CATALOG_PR FAILED, 상태 FAILED 이고 다시 등록 안내") {
                val s = w.status()
                s.state shouldBe RegistrationState.FAILED
                s.pullRequest!!.state shouldBe PullRequestState.CLOSED
                s.step(RegistrationStepKey.CATALOG_PR).status shouldBe StepStatus.FAILED
                s
                    .step(RegistrationStepKey.CATALOG_PR)
                    .actions
                    .last()
                    .label shouldContain "다시 등록"
                w.calls shouldBe emptyList()
            }
        }

        Given("병합 뒤 빌드 영역이 아직 없다") {
            val w = World().apply { merged() }.apply { build = BuildAreaState.MISSING }
            Then("BUILD_AREA WAITING 이고 배포 프로젝트부터는 읽지 않는다") {
                val s = w.status()
                s.state shouldBe RegistrationState.PREPARING
                s.step(RegistrationStepKey.CATALOG_PR).status shouldBe StepStatus.DONE
                s.step(RegistrationStepKey.BUILD_AREA).status shouldBe StepStatus.WAITING
                s.step(RegistrationStepKey.BUILD_AREA).detail!! shouldContain "Argo CD 동기화 대기"
                s.step(RegistrationStepKey.DEPLOY_PROJECT).status shouldBe StepStatus.PENDING
                w.calls shouldBe listOf("buildArea")
            }
        }

        Given("빌드 영역이 진행 중") {
            Then("동기화·기동 중도 WAITING") {
                val w = World().apply { merged() }.apply { build = BuildAreaState.PROGRESSING }
                w.status().step(RegistrationStepKey.BUILD_AREA).status shouldBe StepStatus.WAITING
            }
        }

        Given("배포 프로젝트가 아직 없다") {
            val w = World().apply { merged() }.apply { project = false }
            Then("DEPLOY_PROJECT WAITING 이고 저장소는 읽지 않는다") {
                val s = w.status()
                s.step(RegistrationStepKey.DEPLOY_PROJECT).status shouldBe StepStatus.WAITING
                s.step(RegistrationStepKey.GITOPS_REPOSITORY).status shouldBe StepStatus.PENDING
                w.calls shouldBe listOf("buildArea", "project")
            }
        }

        Given("저장소가 없거나 포털 App 이 설치되지 않았다") {
            val w = World().apply { merged() }.apply { installed = false }
            Then("GITOPS_REPOSITORY ACTION_REQUIRED 와 수동 항목, 대조는 PENDING 이고 드라이런을 하지 않는다") {
                val s = w.status()
                s.step(RegistrationStepKey.GITOPS_REPOSITORY).status shouldBe StepStatus.ACTION_REQUIRED
                s.step(RegistrationStepKey.GITOPS_REPOSITORY).actions.size shouldBe 3
                s.step(RegistrationStepKey.RECONCILE).status shouldBe StepStatus.PENDING
                w.calls shouldBe listOf("buildArea", "project", "installed")
            }
        }

        Given("앞 단계가 모두 끝났다") {
            Then("드라이런 변경 없음이면 RECONCILE DONE 이고 상태 READY (TEAM_ADMINS 는 늘 MANUAL)") {
                val w = World().apply { merged() }
                val s = w.status()
                s.state shouldBe RegistrationState.READY
                s.statuses() shouldBe List(5) { StepStatus.DONE } + StepStatus.MANUAL
                s
                    .step(RegistrationStepKey.TEAM_ADMINS)
                    .actions
                    .single()
                    .label shouldContain "kim"
                w.calls shouldBe listOf("buildArea", "project", "installed", "preview")
            }
            Then("드라이런 변경 있음이면 ACTION_REQUIRED(포털 적용 버튼과 로컬 명령)") {
                val w = World().apply { merged() }.apply { preview = ReconcilePreview(true, null) }
                val step = w.status().step(RegistrationStepKey.RECONCILE)
                step.status shouldBe StepStatus.ACTION_REQUIRED
                step.actions.map { it.kind } shouldBe listOf(NextActionKind.RECONCILE, NextActionKind.COMMAND)
                step.actions.first().href shouldBe null
                step.actions.first().command shouldBe null
                step.actions.last().command shouldBe "make provision TARGET=tenants/team-order DRY_RUN=false"
            }
            Then("단계 오류면 FAILED 와 오류 코드") {
                val w =
                    World().apply { merged() }.apply {
                        preview =
                            ReconcilePreview(false, ReconcilePreviewFailure("GITOPS_REPOSITORY", "SCM_APP_NOT_INSTALLED", "프로비저너 App 이 없다"))
                    }
                val s = w.status()
                s.step(RegistrationStepKey.RECONCILE).status shouldBe StepStatus.FAILED
                s.step(RegistrationStepKey.RECONCILE).detail!! shouldContain "SCM_APP_NOT_INSTALLED"
                s.state shouldBe RegistrationState.PREPARING
            }
            Then("드라이런이 예외로 끝나도 FAILED 이고 원문은 싣지 않는다") {
                val w = World().apply { merged() }.apply { previewError = IllegalStateException("secret-token-123") }
                val step = w.status().step(RegistrationStepKey.RECONCILE)
                step.status shouldBe StepStatus.FAILED
                (step.detail ?: "") shouldBe "대조 점검에 실패했습니다 (상세는 포털 로그)"
            }
            Then("프로비저너가 없으면 RECONCILE UNKNOWN 과 로컬 명령이고 READY 가 아니다") {
                val w = World().apply { merged() }.apply { provisioner = false }
                val s = w.status()
                val step = s.step(RegistrationStepKey.RECONCILE)
                step.status shouldBe StepStatus.UNKNOWN
                step.actions.single().kind shouldBe NextActionKind.COMMAND
                step.actions.single().command shouldBe "make provision TARGET=tenants/team-order DRY_RUN=false"
                s.state shouldBe RegistrationState.PREPARING
                w.calls shouldNotContain "preview"
            }
        }

        Given("GitOps 저장소를 쓰지 않는 팀") {
            val w = World().apply { merged(withoutRepo) }
            Then("배포 프로젝트·저장소 단계는 NOT_APPLICABLE 이고 읽지 않으며 READY 가 될 수 있다") {
                val s = w.status()
                s.step(RegistrationStepKey.DEPLOY_PROJECT).status shouldBe StepStatus.NOT_APPLICABLE
                s.step(RegistrationStepKey.GITOPS_REPOSITORY).status shouldBe StepStatus.NOT_APPLICABLE
                s.state shouldBe RegistrationState.READY
                w.calls shouldBe listOf("buildArea", "preview")
            }
        }

        Given("사람이 직접 등록한 팀(등록 PR 없음, 카탈로그에 있음)") {
            Then("CATALOG_PR 은 DONE 이고 pullRequest 는 null") {
                val w = World().apply { catalog.files[team.value] = withRepo }
                val s = w.status()
                s.pullRequest shouldBe null
                s.step(RegistrationStepKey.CATALOG_PR).status shouldBe StepStatus.DONE
            }
        }

        Given("카탈로그에도 등록 PR 도 없는 팀") {
            Then("404 TENANT_NOT_FOUND") {
                shouldThrow<TenantNotFoundException> { World().status() }
            }
        }

        Given("포털 App 이 카탈로그 저장소에 없다") {
            Then("503 CATALOG_WRITE_UNAVAILABLE") {
                shouldThrow<CatalogWriteUnavailableException> { World().apply { catalog.installed = false }.status() }
            }
        }

        Given("판정 결과 캐시") {
            val w = World().apply { merged() }.apply { build = BuildAreaState.MISSING }
            Then("30초 안에는 원본을 다시 읽지 않고, 지나면 다시 판정한다") {
                w.status().step(RegistrationStepKey.BUILD_AREA).status shouldBe StepStatus.WAITING
                w.build = BuildAreaState.READY
                w.now = w.now.plusSeconds(29)
                w.status().step(RegistrationStepKey.BUILD_AREA).status shouldBe StepStatus.WAITING
                w.calls shouldBe listOf("buildArea")
                w.now = w.now.plusSeconds(2)
                w.status().step(RegistrationStepKey.BUILD_AREA).status shouldBe StepStatus.DONE
            }
        }
    })
