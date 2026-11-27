package io.telos.portal.delivery.application.port.inbound.platform

import io.telos.portal.delivery.domain.model.TenantId

/**
 * 팀 등록 상태 (design.md §3.11.3, 계획 portal-tenant-registration "등록 상태 판정"). 원본(PR, Argo CD, GitHub, 프로비저너 드라이런)을
 * 그때 읽어 판정하고 테넌트별로 30초 둔다. 앞 단계가 끝나지 않으면 뒤 단계 원본은 읽지 않는다
 */
interface TenantRegistrationStatusInPort {
    /**
     * 단계별 상태와 다음 할 일. 카탈로그에도 없고 등록 PR 도 없으면 TenantNotFoundException,
     * 포털 App 이 카탈로그 저장소에 없으면 CatalogWriteUnavailableException, GitHub 실패는 ScmApiFailedException
     */
    fun status(tenant: TenantId): RegistrationStatus
}
