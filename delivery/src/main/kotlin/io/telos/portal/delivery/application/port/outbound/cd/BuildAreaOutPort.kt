package io.telos.portal.delivery.application.port.outbound.cd

import io.telos.portal.delivery.domain.model.TenantId

/** 팀 빌드 영역 (ApplicationSet build-namespaces 가 만드는 Application build-<id>, 포털 조회 계정으로 읽는다) */
interface BuildAreaOutPort {
    /** 빌드 영역 상태. 도구 호출이 실패하면 ToolApiException */
    fun buildArea(tenant: TenantId): BuildAreaState
}
