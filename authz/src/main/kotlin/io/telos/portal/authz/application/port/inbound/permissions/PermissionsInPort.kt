package io.telos.portal.authz.application.port.inbound.permissions

import io.telos.portal.authz.domain.model.Principal

/** 화면이 메뉴·버튼을 계산할 권한 요약 (design.md §3.13.5). 보안 통제가 아니고 감사 기록에 남기지 않는다 */
interface PermissionsInPort {
    /**
     * 제품 요약과, 리소스마다 그 종류의 버튼 액션 판정을 돌려준다.
     * resources 는 TRN 원문이고 50개까지다. 형식이 틀리거나 너무 많으면 InvalidResourceException
     */
    fun permissions(
        principal: Principal,
        resources: List<String>,
    ): PermissionsResult
}
