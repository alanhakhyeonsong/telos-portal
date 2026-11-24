package io.telos.portal.delivery.application.port.outbound.registry

import io.telos.portal.delivery.domain.model.AppName
import io.telos.portal.delivery.domain.model.TenantId

/** 컨테이너 레지스트리(container-registry 역할) 이미지 조회. 포털 조회 robot 으로 읽는다 (design.md §3.11.4) */
interface ImageRegistryOutPort {
    /**
     * 앱 이미지(프로젝트 <tenant>, 저장소 <app>) 한 쪽, push 시각 내림차순. SBOM·서명 같은 부속 아티팩트는 빼고 이미지마다 표시로 준다.
     * 저장소가 없으면 null. 도구 호출이 실패하면 ToolApiException
     */
    fun images(
        tenant: TenantId,
        app: AppName,
        page: Int,
        pageSize: Int,
    ): RegistryImagePage?
}
