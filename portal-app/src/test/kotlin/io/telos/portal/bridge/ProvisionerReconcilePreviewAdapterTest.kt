package io.telos.portal.bridge

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import io.telos.portal.delivery.application.port.outbound.reconcile.ReconcilePreview
import io.telos.portal.delivery.application.port.outbound.reconcile.ReconcilePreviewFailure
import io.telos.portal.delivery.domain.model.TenantId
import io.telos.portal.provisioner.application.port.inbound.reconcile.ReconcileTenantInPort
import io.telos.portal.provisioner.domain.exception.CatalogInvalidException
import io.telos.portal.provisioner.domain.exception.ProvisionerErrorCode
import io.telos.portal.provisioner.domain.model.ReconcileFailure
import io.telos.portal.provisioner.domain.model.ReconcileOutcome
import io.telos.portal.provisioner.domain.model.ReconcileReport
import io.telos.portal.provisioner.domain.model.ReconcileStep
import io.telos.portal.provisioner.domain.model.ReconcileTarget
import io.telos.portal.provisioner.domain.model.StepResult
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.support.StaticListableBeanFactory
import io.telos.portal.provisioner.domain.model.TenantId as ProvisionerTenantId

/** 같은 JVM 프로비저너 드라이런: 없으면 available=false, 있으면 드라이런만 부르고 결과를 요약한다 */
class ProvisionerReconcilePreviewAdapterTest {
    private fun adapter(port: ReconcileTenantInPort?): ProvisionerReconcilePreviewAdapter {
        val factory = StaticListableBeanFactory()
        if (port != null) factory.addBean("reconcileTenant", port)
        return ProvisionerReconcilePreviewAdapter(factory.getBeanProvider(ReconcileTenantInPort::class.java))
    }

    @Test
    fun `프로비저너가 없으면 available 은 false 이고 preview 는 부르면 안 된다`() {
        val a = adapter(null)
        a.available() shouldBe false
        shouldThrow<IllegalStateException> { a.preview(TenantId("team-a")) }
    }

    @Test
    fun `드라이런으로만 부르고 변경·실패를 요약한다`() {
        val dryRuns = mutableListOf<Boolean>()
        val a =
            adapter(
                object : ReconcileTenantInPort {
                    override fun reconcile(
                        tenant: ProvisionerTenantId,
                        dryRun: Boolean,
                    ): ReconcileReport {
                        dryRuns += dryRun
                        if (tenant.value == "team-bad") throw CatalogInvalidException("tenants/team-bad.yaml 의 id 가 파일 이름과 다르다")
                        val failure =
                            if (tenant.value == "team-x") {
                                ReconcileFailure(ReconcileStep.GITOPS_REPOSITORY, ProvisionerErrorCode.SCM_APP_NOT_INSTALLED, "App 없음")
                            } else {
                                null
                            }
                        return ReconcileReport(
                            ReconcileTarget.Tenant(tenant),
                            dryRun,
                            listOf(StepResult(ReconcileStep.IDENTITY, ReconcileOutcome.CREATED)),
                            failure,
                        )
                    }
                },
            )
        a.available() shouldBe true
        a.preview(TenantId("team-a")) shouldBe ReconcilePreview(true, null)
        a.preview(TenantId("team-x")) shouldBe
            ReconcilePreview(true, ReconcilePreviewFailure("GITOPS_REPOSITORY", "SCM_APP_NOT_INSTALLED", "App 없음"))
        a.preview(TenantId("team-bad")).failure!!.code shouldBe "CATALOG_INVALID"
        dryRuns shouldBe listOf(true, true, true)
    }
}
