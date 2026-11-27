package io.telos.portal.delivery.application.port.inbound.platform

import io.telos.portal.delivery.domain.model.EnvironmentId
import io.telos.portal.delivery.domain.model.QuotaPreset
import io.telos.portal.delivery.domain.model.TenantId

/** 등록 폼 선택지 (API 계약 GET /api/platform/tenant-registration/options) */
data class RegistrationOptions(
    val idMaxLength: Int,
    val quotaPresets: List<QuotaPreset>,
    /** 논리 환경이 mgmt 가 아닌 CLUSTER_ID (telos.portal.environments) */
    val targetClusters: List<EnvironmentId>,
)

/** 등록 요청. 입력 원문이라 비어 있을 수 있고, 유스케이스가 필드별로 검사한다(400 VALIDATION_FAILED) */
data class RegisterTenantCommand(
    val id: String?,
    val displayName: String?,
    val quotaPreset: String?,
    val targetClusters: List<String>?,
    val gitopsRepository: Boolean?,
    val teamAdmins: List<String>?,
    val reason: String?,
    val requestedBy: String,
    val requestId: String,
)

/** 카탈로그 PR 상태 */
enum class PullRequestState {
    OPEN,
    MERGED,
    CLOSED,
}

data class RegistrationPullRequest(
    val number: Long,
    val url: String,
    val state: PullRequestState,
)

/** 등록 요청 결과: 열린 카탈로그 PR */
data class RegistrationReceipt(
    val tenant: TenantId,
    val pullRequest: RegistrationPullRequest,
)

/** 등록 상태 (API 계약 state). READY 는 TEAM_ADMINS 를 뺀 모든 단계가 DONE 이나 NOT_APPLICABLE 이다 */
enum class RegistrationState {
    REGISTERING,
    PREPARING,
    READY,
    FAILED,
}

/** 등록 단계 (순서대로) */
enum class RegistrationStepKey {
    CATALOG_PR,
    BUILD_AREA,
    DEPLOY_PROJECT,
    GITOPS_REPOSITORY,
    RECONCILE,
    TEAM_ADMINS,
}

/**
 * 단계 상태. PENDING 은 앞 단계가 끝나지 않아 원본을 읽지 않았다, UNKNOWN 은 판정 수단이 없다(프로비저너 꺼짐),
 * MANUAL 은 포털이 확인하지 못해 안내만 한다
 */
enum class StepStatus {
    DONE,
    WAITING,
    ACTION_REQUIRED,
    FAILED,
    PENDING,
    NOT_APPLICABLE,
    UNKNOWN,
    MANUAL,
}

/**
 * 다음 할 일 종류: 사람이 하는 일, 링크, 로컬 명령, 포털 대조 적용(테넌트 단위, platform:Reconcile).
 * RECONCILE 은 화면이 POST /api/platform/tenants/{tenant}/reconcile?dryRun=false 를 부르는 버튼으로 보인다(계획 portal-tenant-registration TR-b)
 */
enum class NextActionKind {
    MANUAL,
    LINK,
    COMMAND,
    RECONCILE,
}

/** 다음 할 일. href 는 LINK, command 는 COMMAND 일 때만 값이 있다. RECONCILE 은 둘 다 없다(대상은 등록 상태의 테넌트). 팩토리로만 만든다 */
@ConsistentCopyVisibility
data class NextAction private constructor(
    val kind: NextActionKind,
    val label: String,
    val href: String?,
    val command: String?,
) {
    companion object {
        fun manual(label: String) = NextAction(NextActionKind.MANUAL, label, null, null)

        fun link(
            label: String,
            href: String,
        ) = NextAction(NextActionKind.LINK, label, href, null)

        fun command(
            label: String,
            command: String,
        ) = NextAction(NextActionKind.COMMAND, label, null, command)

        fun reconcile(label: String) = NextAction(NextActionKind.RECONCILE, label, null, null)
    }
}

data class RegistrationStepResult(
    val key: RegistrationStepKey,
    val status: StepStatus,
    val detail: String?,
    val actions: List<NextAction>,
)

data class RegistrationStatus(
    val tenant: TenantId,
    val state: RegistrationState,
    /** 등록 PR. 사람이 직접 등록한 팀이면 null */
    val pullRequest: RegistrationPullRequest?,
    val steps: List<RegistrationStepResult>,
)
