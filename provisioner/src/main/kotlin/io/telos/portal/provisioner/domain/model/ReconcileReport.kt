package io.telos.portal.provisioner.domain.model

import io.telos.portal.provisioner.domain.exception.ProvisionerErrorCode

/** 대조 단계. 도구 이름이 아니라 역할 이름이다 (design.md §3.16). */
enum class ReconcileStep {
    IDENTITY,
    CONTAINER_REGISTRY,
    SECRETS,
    TARGET_CLUSTER,
    BUILD_NAMESPACE,
    GITOPS_REPOSITORY,
    SOURCE_REPOSITORY,
    CI_PIPELINE,
    APP_NAMESPACE,
}

/** 단계 하나의 결과 (design.md §3.14.1 "대조"). */
enum class ReconcileOutcome {
    CREATED,
    UPDATED,
    UNCHANGED,
    SKIPPED,
}

data class StepResult(
    val step: ReconcileStep,
    val outcome: ReconcileOutcome,
    /** 사람이 읽는 설명. SKIPPED 이면 사유. 비밀값을 넣지 않는다 */
    val detail: String? = null,
) {
    init {
        require(outcome != ReconcileOutcome.SKIPPED || !detail.isNullOrBlank()) { "SKIPPED 는 사유가 있어야 한다" }
    }
}

/** 단계가 실패하면 그 대상의 다음 단계로 가지 않는다. 이미 적용한 것은 되돌리지 않는다. */
data class ReconcileFailure(
    val step: ReconcileStep,
    val code: ProvisionerErrorCode,
    val message: String,
)

sealed interface ReconcileTarget {
    data class Tenant(
        val tenant: TenantId,
    ) : ReconcileTarget

    data class App(
        val tenant: TenantId,
        val app: AppName,
    ) : ReconcileTarget
}

data class ReconcileReport(
    val target: ReconcileTarget,
    val dryRun: Boolean,
    val steps: List<StepResult>,
    val failure: ReconcileFailure? = null,
) {
    /** 두 번째 실행에서 false 여야 한다 (멱등) */
    val changed: Boolean
        get() = steps.any { it.outcome == ReconcileOutcome.CREATED || it.outcome == ReconcileOutcome.UPDATED }

    val succeeded: Boolean
        get() = failure == null
}

/** 전체 대조. 하나가 실패해도 나머지는 계속하고 실패 목록을 함께 돌려준다. */
data class ReconcileAllReport(
    val dryRun: Boolean,
    val reports: List<ReconcileReport>,
    /** 원하는 상태에서 빠졌지만 도구에 남은 대상. 5-4 는 지우지 않고 보고만 한다 */
    val orphans: List<ReconcileTarget> = emptyList(),
) {
    val failures: List<ReconcileReport>
        get() = reports.filterNot { it.succeeded }
}
