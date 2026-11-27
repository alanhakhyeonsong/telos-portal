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
    /**
     * 이 환경이 테넌트의 CI 배포 환경(DEPLOY_ENV)인지 (Application 라벨 telos.io/deploy-env, 테넌트 ApplicationSet 이 카탈로그의 첫 배포 대상에 단다).
     * 라벨이 없으면 null 이고 판정은 설정 기본값으로 한다(DeployEnvPolicy). app.yaml autoDeploy 와는 다른 값이다
     */
    val deployEnv: Boolean? = null,
)
