package io.telos.portal.delivery.application.port.inbound.connect

import io.telos.portal.delivery.domain.model.AppName
import io.telos.portal.delivery.domain.model.EnvironmentId
import io.telos.portal.delivery.domain.model.GitRepository
import io.telos.portal.delivery.domain.model.TenantId
import io.telos.portal.delivery.domain.model.WorkloadType

/** 연결 요청. environments 가 비면 팀의 첫 환경 하나다 */
data class ConnectCommand(
    val tenant: TenantId,
    val app: AppName,
    val source: GitRepository,
    val environments: List<EnvironmentId>,
    val workload: WorkloadType,
    val containerPort: Int,
    val autoDeploy: Boolean,
    val requestedBy: String,
    val requestId: String,
)

data class ConnectResult(
    val app: AppName,
    val branch: String,
    val pullRequestUrl: String,
)

/**
 * 연결 단계. PULL_REQUEST_OPEN → (병합) → WAITING_RECONCILE(앱 정의는 있고 CI Job 이 아직 없다) → READY.
 * PULL_REQUEST_CLOSED 는 병합하지 않고 닫았다(다시 요청할 수 있다)
 */
enum class ConnectionState {
    PULL_REQUEST_OPEN,
    PULL_REQUEST_CLOSED,
    WAITING_RECONCILE,
    READY,
}

data class ConnectionStatus(
    val app: AppName,
    val state: ConnectionState,
    /** 가장 최근 연결 PR. 사람이 직접 만든 앱이면 null */
    val pullRequestUrl: String?,
    /** 앱 정의가 있을 때 GitOps 도구에 생긴 환경 (ApplicationSet 이 만든다) */
    val environments: List<EnvironmentId>,
    val ciJob: Boolean,
)
