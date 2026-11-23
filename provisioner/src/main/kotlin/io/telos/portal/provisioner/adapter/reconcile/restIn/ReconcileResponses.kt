package io.telos.portal.provisioner.adapter.reconcile.restIn

import io.telos.portal.provisioner.domain.model.ReconcileAllReport
import io.telos.portal.provisioner.domain.model.ReconcileReport
import io.telos.portal.provisioner.domain.model.ReconcileTarget

/** 관리 API 응답 (대조 결과). 도메인 모델을 그대로 내보내지 않고 문자열로 바꾼다. 비밀값은 담지 않는다 */
data class ReconcileResponse(
    val target: String,
    val dryRun: Boolean,
    val changed: Boolean,
    val steps: List<StepResponse>,
    val failure: FailureResponse?,
) {
    companion object {
        fun from(r: ReconcileReport) =
            ReconcileResponse(
                target =
                    when (val t = r.target) {
                        is ReconcileTarget.Tenant -> t.tenant.value
                        is ReconcileTarget.App -> "${t.tenant.value}/${t.app.value}"
                    },
                dryRun = r.dryRun,
                changed = r.changed,
                steps = r.steps.map { StepResponse(it.step.name, it.outcome.name, it.detail) },
                failure = r.failure?.let { FailureResponse(it.step.name, it.code.name, it.message) },
            )
    }
}

data class StepResponse(
    val step: String,
    val outcome: String,
    val detail: String?,
)

data class FailureResponse(
    val step: String,
    val code: String,
    val message: String,
)

/** 전체 대조. failures 는 실패한 대상 수 */
data class ReconcileAllResponse(
    val dryRun: Boolean,
    val reports: List<ReconcileResponse>,
    val failures: Int,
) {
    companion object {
        fun from(
            dryRun: Boolean,
            report: ReconcileAllReport,
        ) = ReconcileAllResponse(dryRun, report.reports.map(ReconcileResponse::from), report.failures.size)
    }
}

/** 요청 오류 (식별자 형식 등) */
data class ErrorResponse(
    val code: String,
    val message: String?,
)
