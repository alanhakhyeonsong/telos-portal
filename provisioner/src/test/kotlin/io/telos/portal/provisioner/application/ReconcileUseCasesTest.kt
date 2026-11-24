package io.telos.portal.provisioner.application

import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldNotContain
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import io.telos.portal.common.http.ToolApiException
import io.telos.portal.provisioner.application.port.inbound.reconcile.ReconcileAppCommand
import io.telos.portal.provisioner.application.port.inbound.reconcile.ReconcileAppInPort
import io.telos.portal.provisioner.application.port.inbound.reconcile.ReconcileTenantInPort
import io.telos.portal.provisioner.application.port.outbound.catalog.TenantCatalogOutPort
import io.telos.portal.provisioner.application.service.ReconcileAllUseCase
import io.telos.portal.provisioner.application.service.ReconcileAppUseCase
import io.telos.portal.provisioner.application.service.ReconcileTenantUseCase
import io.telos.portal.provisioner.application.service.step.BuildNamespaceStep
import io.telos.portal.provisioner.application.service.step.GitOpsRepositoryStep
import io.telos.portal.provisioner.application.service.step.IdentityStep
import io.telos.portal.provisioner.application.service.step.RegistryStep
import io.telos.portal.provisioner.application.service.step.SigningAndAccessStep
import io.telos.portal.provisioner.application.service.step.TargetClusterStep
import io.telos.portal.provisioner.domain.exception.ProvisionerErrorCode
import io.telos.portal.provisioner.domain.exception.ReconcileStepException
import io.telos.portal.provisioner.domain.model.AppName
import io.telos.portal.provisioner.domain.model.AppSpec
import io.telos.portal.provisioner.domain.model.ReconcileFailure
import io.telos.portal.provisioner.domain.model.ReconcileOutcome
import io.telos.portal.provisioner.domain.model.ReconcileReport
import io.telos.portal.provisioner.domain.model.ReconcileStep
import io.telos.portal.provisioner.domain.model.ReconcileTarget
import io.telos.portal.provisioner.domain.model.StepResult
import io.telos.portal.provisioner.domain.model.TenantId
import io.telos.portal.provisioner.domain.model.TenantSpec

/**
 * 유스케이스의 순서·중단 규칙. 대조 단계(Step)는 단계마다 시험(ReconcileStepsTest·PlatformStepsTest)이 있으므로
 * 여기서는 Step 목을 허용한다 (CLAUDE.md §7 시험 지침). 그 밖의 협력 객체는 OutPort 만 목으로 둔다
 */
class ReconcileUseCasesTest :
    BehaviorSpec({
        val a = TenantSpec(TenantId("team-a"), "git@github.com:o/a.git")
        val b = TenantSpec(TenantId("team-b"), null)
        val ok = { s: ReconcileStep -> StepResult(s, ReconcileOutcome.UNCHANGED) }

        Given("테넌트 파일이 없다") {
            val catalog = mockk<TenantCatalogOutPort> { every { findTenant(TenantId("none")) } returns null }
            When("테넌트를 대조하면") {
                val report =
                    ReconcileTenantUseCase(
                        catalog,
                        mockk(),
                        mockk(),
                        mockk(),
                        mockk(),
                        mockk(),
                        mockk(),
                    ).reconcile(TenantId("none"), true)
                Then("TENANT_NOT_FOUND 실패 보고서") { report.failure!!.code shouldBe ProvisionerErrorCode.TENANT_NOT_FOUND }
            }
        }

        Given("다섯 번째 단계(빌드 네임스페이스)가 실패하는 테넌트") {
            val catalog = mockk<TenantCatalogOutPort> { every { findTenant(a.id) } returns a }
            val identity = mockk<IdentityStep> { every { run(a, false) } returns ok(ReconcileStep.IDENTITY) }
            val registry = mockk<RegistryStep> { every { run(a, false) } returns ok(ReconcileStep.CONTAINER_REGISTRY) }
            val signing = mockk<SigningAndAccessStep> { every { run(a, false) } returns ok(ReconcileStep.SECRETS) }
            val target = mockk<TargetClusterStep> { every { run(a, false) } returns ok(ReconcileStep.TARGET_CLUSTER) }
            val build =
                mockk<BuildNamespaceStep> {
                    every { run(a, false) } throws ReconcileStepException(ProvisionerErrorCode.BUILD_NAMESPACE_NOT_READY, "없음")
                }
            val gitops = mockk<GitOpsRepositoryStep>()
            When("적용 모드로 대조하면") {
                val report = ReconcileTenantUseCase(catalog, identity, registry, signing, target, build, gitops).reconcile(a.id, false)
                Then("앞 단계 결과는 남기고 다음 단계로 가지 않는다") {
                    report.steps.map { it.step } shouldBe
                        listOf(
                            ReconcileStep.IDENTITY,
                            ReconcileStep.CONTAINER_REGISTRY,
                            ReconcileStep.SECRETS,
                            ReconcileStep.TARGET_CLUSTER,
                        )
                    report.failure!!.step shouldBe ReconcileStep.BUILD_NAMESPACE
                    verify(exactly = 0) { gitops.run(any(), any()) }
                }
            }
        }

        Given("도구 API 가 실패한다") {
            val catalog = mockk<TenantCatalogOutPort> { every { findTenant(a.id) } returns a }
            When("도구 클라이언트 예외면") {
                val identity =
                    mockk<IdentityStep> {
                        every { run(a, true) } throws
                            ToolApiException("GET", "/admin/realms/telos/groups", 403)
                    }
                val report = ReconcileTenantUseCase(catalog, identity, mockk(), mockk(), mockk(), mockk(), mockk()).reconcile(a.id, true)
                Then("TOOL_API_FAILED 이고 메서드·경로·상태만 싣는다") {
                    report.failure!!.code shouldBe ProvisionerErrorCode.TOOL_API_FAILED
                    report.failure.message shouldBe "도구 API 실패: GET /admin/realms/telos/groups → HTTP 403"
                }
            }
            When("그 밖의 예외 메시지에 응답 원문이 섞였으면") {
                val identity = mockk<IdentityStep> { every { run(a, true) } throws IllegalStateException("body: {\"secret\":\"s3cr3t\"}") }
                val report = ReconcileTenantUseCase(catalog, identity, mockk(), mockk(), mockk(), mockk(), mockk()).reconcile(a.id, true)
                Then("보고서에는 클래스 이름만 싣는다") {
                    report.failure!!.message shouldBe "도구 API 실패: IllegalStateException (상세는 프로비저너 로그)"
                    report.failure.message shouldNotContain "s3cr3t"
                }
            }
        }

        Given("owners 에 테넌트가 없는 앱") {
            val catalog =
                mockk<TenantCatalogOutPort> {
                    every { findTenant(a.id) } returns a
                    every { findApp(a, AppName("x")) } returns AppSpec(a.id, AppName("x"), listOf("team-b"), listOf("alpha"), null)
                }
            When("앱을 대조하면") {
                val report =
                    ReconcileAppUseCase(
                        catalog,
                        mockk(),
                        mockk(),
                        mockk(),
                    ).reconcile(ReconcileAppCommand(a.id, AppName("x"), true))
                Then("APP_OWNER_MISMATCH") { report.failure!!.code shouldBe ProvisionerErrorCode.APP_OWNER_MISMATCH }
            }
        }

        Given("테넌트 두 개 중 하나가 실패한다") {
            val catalog =
                mockk<TenantCatalogOutPort> {
                    every { listTenants() } returns listOf(a, b)
                    every { listApps(b) } returns emptyList()
                }
            val tenants =
                mockk<ReconcileTenantInPort> {
                    every { reconcile(a.id, true) } returns
                        ReconcileReport(
                            ReconcileTarget.Tenant(a.id),
                            true,
                            emptyList(),
                            ReconcileFailure(ReconcileStep.IDENTITY, ProvisionerErrorCode.TOOL_API_FAILED, "x"),
                        )
                    every { reconcile(b.id, true) } returns ReconcileReport(ReconcileTarget.Tenant(b.id), true, emptyList())
                }
            When("전체 대조하면") {
                val all = ReconcileAllUseCase(catalog, tenants, mockk<ReconcileAppInPort>()).reconcileAll(true)
                Then("실패한 테넌트의 앱은 건너뛰고 나머지 테넌트는 계속한다") {
                    all.reports.size shouldBe 2
                    all.failures.size shouldBe 1
                    verify(exactly = 0) { catalog.listApps(a) }
                }
            }
        }
    })
