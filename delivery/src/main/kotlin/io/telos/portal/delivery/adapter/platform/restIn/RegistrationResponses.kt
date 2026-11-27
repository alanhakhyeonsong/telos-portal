package io.telos.portal.delivery.adapter.platform.restIn

import io.telos.portal.delivery.application.port.inbound.platform.NextAction
import io.telos.portal.delivery.application.port.inbound.platform.RegistrationOptions
import io.telos.portal.delivery.application.port.inbound.platform.RegistrationPullRequest
import io.telos.portal.delivery.application.port.inbound.platform.RegistrationReceipt
import io.telos.portal.delivery.application.port.inbound.platform.RegistrationStatus
import io.telos.portal.delivery.application.port.inbound.platform.RegistrationStepResult
import io.telos.portal.delivery.domain.model.QuotaPreset

/** 등록 폼 선택지 (API 계약 GET /api/platform/tenant-registration/options) */
data class RegistrationOptionsResponse(
    val idMaxLength: Int,
    val quotaPresets: List<QuotaPresetResponse>,
    val targetClusters: List<String>,
) {
    companion object {
        fun from(o: RegistrationOptions) =
            RegistrationOptionsResponse(o.idMaxLength, o.quotaPresets.map(QuotaPresetResponse::from), o.targetClusters.map { it.value })
    }
}

data class QuotaPresetResponse(
    val name: String,
    val pods: String,
    val requestsCpu: String,
    val requestsMemory: String,
    val limitsMemory: String,
) {
    companion object {
        fun from(p: QuotaPreset) =
            QuotaPresetResponse(p.name, p.quota.pods, p.quota.requestsCpu, p.quota.requestsMemory, p.quota.limitsMemory)
    }
}

/** state: OPEN, MERGED, CLOSED */
data class PullRequestResponse(
    val number: Long,
    val url: String,
    val state: String,
) {
    companion object {
        fun from(p: RegistrationPullRequest) = PullRequestResponse(p.number, p.url, p.state.name)
    }
}

/** 등록 요청 결과 (201). 등록 상태 주소는 Location 헤더다 */
data class RegistrationResponse(
    val tenant: String,
    val pullRequest: PullRequestResponse,
) {
    companion object {
        fun from(r: RegistrationReceipt) = RegistrationResponse(r.tenant.value, PullRequestResponse.from(r.pullRequest))
    }
}

/** kind: MANUAL, LINK(href), COMMAND(command), RECONCILE(포털 테넌트 대조 적용 버튼, href·command 없음) */
data class NextActionResponse(
    val kind: String,
    val label: String,
    val href: String?,
    val command: String?,
) {
    companion object {
        fun from(a: NextAction) = NextActionResponse(a.kind.name, a.label, a.href, a.command)
    }
}

/** status: DONE, WAITING, ACTION_REQUIRED, FAILED, PENDING, NOT_APPLICABLE, UNKNOWN, MANUAL */
data class RegistrationStepResponse(
    val key: String,
    val status: String,
    val detail: String?,
    val actions: List<NextActionResponse>,
) {
    companion object {
        fun from(s: RegistrationStepResult) =
            RegistrationStepResponse(s.key.name, s.status.name, s.detail, s.actions.map(NextActionResponse::from))
    }
}

/** 등록 상태 (API 계약 GET /api/platform/tenants/{id}/registration). state: REGISTERING, PREPARING, READY, FAILED */
data class RegistrationStatusResponse(
    val tenant: String,
    val state: String,
    val pullRequest: PullRequestResponse?,
    val steps: List<RegistrationStepResponse>,
) {
    companion object {
        fun from(s: RegistrationStatus) =
            RegistrationStatusResponse(
                s.tenant.value,
                s.state.name,
                s.pullRequest?.let(PullRequestResponse::from),
                s.steps.map(RegistrationStepResponse::from),
            )
    }
}
