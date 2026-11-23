package io.telos.portal.provisioner.domain.model

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import io.telos.portal.provisioner.domain.exception.ProvisionerErrorCode
import org.junit.jupiter.api.Test

class ReconcileReportTest {
    private val tenant = ReconcileTarget.Tenant(TenantId("team-sample"))

    @Test
    fun `생성·변경이 하나라도 있으면 changed 다`() {
        val report =
            ReconcileReport(
                tenant,
                dryRun = true,
                steps =
                    listOf(
                        StepResult(ReconcileStep.IDENTITY, ReconcileOutcome.UNCHANGED),
                        StepResult(ReconcileStep.CONTAINER_REGISTRY, ReconcileOutcome.UPDATED),
                    ),
            )
        report.changed shouldBe true
        report.succeeded shouldBe true
    }

    @Test
    fun `모두 unchanged 나 skipped 면 changed 가 아니다 (멱등)`() {
        val report =
            ReconcileReport(
                tenant,
                dryRun = false,
                steps =
                    listOf(
                        StepResult(ReconcileStep.IDENTITY, ReconcileOutcome.UNCHANGED),
                        StepResult(ReconcileStep.GITOPS_REPOSITORY, ReconcileOutcome.SKIPPED, "로컬 프로필 보호 브랜치 예외"),
                    ),
            )
        report.changed shouldBe false
    }

    @Test
    fun `skipped 는 사유가 있어야 한다`() {
        shouldThrow<IllegalArgumentException> { StepResult(ReconcileStep.SECRETS, ReconcileOutcome.SKIPPED) }
        shouldThrow<IllegalArgumentException> { StepResult(ReconcileStep.SECRETS, ReconcileOutcome.SKIPPED, " ") }
    }

    @Test
    fun `전체 대조는 실패한 대상만 failures 로 모은다`() {
        val failed =
            ReconcileReport(
                ReconcileTarget.Tenant(TenantId("team-b")),
                dryRun = false,
                steps = emptyList(),
                failure = ReconcileFailure(ReconcileStep.BUILD_NAMESPACE, ProvisionerErrorCode.BUILD_NAMESPACE_NOT_READY, "빌드 네임스페이스 없음"),
            )
        val ok = ReconcileReport(tenant, dryRun = false, steps = emptyList())
        ReconcileAllReport(dryRun = false, reports = listOf(ok, failed)).failures shouldBe listOf(failed)
    }
}
