package io.telos.portal.delivery.application.port.outbound.cd

import io.telos.portal.delivery.domain.model.CommitSha
import io.telos.portal.delivery.domain.model.DeliveryScope
import io.telos.portal.delivery.domain.model.GitRepository
import io.telos.portal.delivery.domain.model.HealthStatus
import io.telos.portal.delivery.domain.model.SyncStatus
import java.time.Instant

data class AppSyncState(
    val scope: DeliveryScope,
    /** 값 파일을 읽는 테넌트 GitOps 저장소 */
    val repository: GitRepository,
    /** GitOps 도구가 비교·동기화한 그 저장소 커밋 */
    val revision: CommitSha,
    val sync: SyncStatus,
    val health: HealthStatus,
    /** 마지막 동기화 작업이 실패했다 */
    val operationFailed: Boolean,
    val observedAt: Instant,
)
