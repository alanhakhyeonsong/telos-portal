package io.telos.portal.provisioner.application

import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import io.telos.portal.provisioner.application.port.inbound.ReconcileAppInPort
import io.telos.portal.provisioner.application.port.inbound.ReconcileTenantInPort
import io.telos.portal.provisioner.application.port.outbound.TenantCatalogOutPort
import io.telos.portal.provisioner.application.service.ReconcileAllUseCase
import io.telos.portal.provisioner.application.service.ReconcileAppUseCase
import io.telos.portal.provisioner.application.service.ReconcileTenantUseCase
import io.telos.portal.provisioner.application.service.components.BuildNamespaceStep
import io.telos.portal.provisioner.application.service.components.GitOpsRepositoryStep
import io.telos.portal.provisioner.application.service.components.IdentityStep
import io.telos.portal.provisioner.application.service.components.RegistryStep
import io.telos.portal.provisioner.application.service.components.SigningAndAccessStep
import io.telos.portal.provisioner.application.service.components.TargetClusterStep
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
import org.junit.jupiter.api.Test

class ReconcileUseCasesTest {
    private val a = TenantSpec(TenantId("team-a"), "git@github.com:o/a.git")
    private val b = TenantSpec(TenantId("team-b"), null)
    private val ok = { s: ReconcileStep -> StepResult(s, ReconcileOutcome.UNCHANGED) }

    @Test
    fun `테넌트 파일이 없으면 TENANT_NOT_FOUND`() {
        val catalog = mockk<TenantCatalogOutPort>()
        every { catalog.findTenant(TenantId("none")) } returns null
        val report = ReconcileTenantUseCase(catalog, mockk(), mockk(), mockk(), mockk(), mockk(), mockk()).reconcile(TenantId("none"), true)
        report.failure!!.code shouldBe ProvisionerErrorCode.TENANT_NOT_FOUND
    }

    @Test
    fun `단계가 실패하면 다음 단계로 가지 않고 앞 단계 결과는 남긴다`() {
        val catalog = mockk<TenantCatalogOutPort>()
        every { catalog.findTenant(a.id) } returns a
        val identity = mockk<IdentityStep>()
        val registry = mockk<RegistryStep>()
        val signing = mockk<SigningAndAccessStep>()
        val target = mockk<TargetClusterStep>()
        val build = mockk<BuildNamespaceStep>()
        val gitops = mockk<GitOpsRepositoryStep>()
        every { identity.run(a, false) } returns ok(ReconcileStep.IDENTITY)
        every { registry.run(a, false) } returns ok(ReconcileStep.CONTAINER_REGISTRY)
        every { signing.run(a, false) } returns ok(ReconcileStep.SECRETS)
        every { target.run(a, false) } returns ok(ReconcileStep.TARGET_CLUSTER)
        every { build.run(a, false) } throws ReconcileStepException(ProvisionerErrorCode.BUILD_NAMESPACE_NOT_READY, "없음")
        val report = ReconcileTenantUseCase(catalog, identity, registry, signing, target, build, gitops).reconcile(a.id, false)
        report.steps.map { it.step } shouldBe
            listOf(ReconcileStep.IDENTITY, ReconcileStep.CONTAINER_REGISTRY, ReconcileStep.SECRETS, ReconcileStep.TARGET_CLUSTER)
        report.failure!!.step shouldBe ReconcileStep.BUILD_NAMESPACE
        verify(exactly = 0) { gitops.run(any(), any()) }
    }

    @Test
    fun `도구 API 실패는 TOOL_API_FAILED 로 기록한다`() {
        val catalog = mockk<TenantCatalogOutPort>()
        every { catalog.findTenant(a.id) } returns a
        val identity = mockk<IdentityStep>()
        every { identity.run(a, true) } throws IllegalStateException("GET /groups → HTTP 403")
        val report = ReconcileTenantUseCase(catalog, identity, mockk(), mockk(), mockk(), mockk(), mockk()).reconcile(a.id, true)
        report.failure!!.code shouldBe ProvisionerErrorCode.TOOL_API_FAILED
    }

    @Test
    fun `owners 에 테넌트가 없으면 APP_OWNER_MISMATCH`() {
        val catalog = mockk<TenantCatalogOutPort>()
        every { catalog.findTenant(a.id) } returns a
        every { catalog.findApp(a, AppName("x")) } returns AppSpec(a.id, AppName("x"), listOf("team-b"), listOf("alpha"), null)
        ReconcileAppUseCase(catalog, mockk(), mockk(), mockk()).reconcile(a.id, AppName("x"), true).failure!!.code shouldBe
            ProvisionerErrorCode.APP_OWNER_MISMATCH
    }

    @Test
    fun `전체 대조는 실패한 테넌트의 앱은 건너뛰고 나머지 테넌트는 계속한다`() {
        val catalog = mockk<TenantCatalogOutPort>()
        val tenants = mockk<ReconcileTenantInPort>()
        val apps = mockk<ReconcileAppInPort>()
        every { catalog.listTenants() } returns listOf(a, b)
        every { catalog.listApps(b) } returns emptyList()
        every { tenants.reconcile(a.id, true) } returns
            ReconcileReport(
                ReconcileTarget.Tenant(a.id),
                true,
                emptyList(),
                ReconcileFailure(ReconcileStep.IDENTITY, ProvisionerErrorCode.TOOL_API_FAILED, "x"),
            )
        every { tenants.reconcile(b.id, true) } returns ReconcileReport(ReconcileTarget.Tenant(b.id), true, emptyList())
        val all = ReconcileAllUseCase(catalog, tenants, apps).reconcileAll(true)
        all.reports.size shouldBe 2
        all.failures.size shouldBe 1
        verify(exactly = 0) { catalog.listApps(a) }
    }
}
