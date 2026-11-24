package io.telos.portal.delivery.application.port.outbound.cd

import io.telos.portal.delivery.domain.model.TenantId

/** 팀의 배포 경계(GitOps 도구의 테넌트 프로젝트): 팀 GitOps 저장소와 배포할 수 있는 환경. 포털 조회 계정으로 읽는다 */
interface TenantProjectOutPort {
    /** 팀 프로젝트. 없거나 GitHub GitOps 저장소가 정확히 하나가 아니면 null. 도구 호출이 실패하면 ToolApiException */
    fun project(tenant: TenantId): TenantProject?

    /** 조회할 수 있는 팀 프로젝트 전부(팀 ID 순). 형식이 틀리거나 GitHub GitOps 저장소가 정확히 하나가 아닌 것은 뺀다 */
    fun projects(): Map<TenantId, TenantProject>
}
