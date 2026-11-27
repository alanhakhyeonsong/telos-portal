package io.telos.portal.delivery.application.port.inbound.platform

import io.telos.portal.delivery.domain.model.EnvironmentId
import io.telos.portal.delivery.domain.model.GitRepository
import io.telos.portal.delivery.domain.model.TenantId

/** 목록 행 상태 (계획 portal-tenant-registration TR-D7). 목록은 드라이런을 하지 않는다 */
enum class TenantRowState {
    /** 등록 PR 이 열려 있고 카탈로그에는 아직 없다 */
    REGISTERING,

    /** 카탈로그에 있고 빌드 영역이나 (저장소를 쓰면) 배포 프로젝트가 아직 없다 */
    PREPARING,

    /** 빌드 영역 build-<id> 가 Healthy 이고 (저장소를 쓰면) 배포 프로젝트가 있다 */
    READY,
}

/**
 * 테넌트 한 줄: 팀 GitOps 저장소(쓰지 않거나 등록 중이면 null), 배포할 수 있는 환경(배포 프로젝트 기준), GitOps 도구에 있는 앱 수,
 * 행 상태, 등록 중이면 등록 PR 주소
 */
data class TenantOverview(
    val tenant: TenantId,
    val gitopsRepository: GitRepository?,
    val environments: List<EnvironmentId>,
    val apps: Int,
    val state: TenantRowState,
    val pullRequestUrl: String?,
)

/** 테넌트 목록. catalogAvailable 이 false 면 카탈로그·등록 PR 을 읽지 못해 배포 프로젝트 행만 있다 */
data class TenantList(
    val items: List<TenantOverview>,
    val catalogAvailable: Boolean,
)
