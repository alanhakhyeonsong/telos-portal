package io.telos.portal.authz.application.port.inbound.authorize

import io.telos.portal.authz.domain.model.Principal

/** 판정 질의. action·resource 는 외부 입력이라 문자열로 받아 유스케이스가 검사한다 */
data class AuthorizeQuery(
    val principal: Principal,
    /** product:Verb (예: deploy:Rollback) */
    val action: String,
    /** TRN 원문 */
    val resource: String,
    /** 서버가 만든 요청 추적 ID (감사 기록과 하위 호출을 묶는다) */
    val requestId: String,
)
