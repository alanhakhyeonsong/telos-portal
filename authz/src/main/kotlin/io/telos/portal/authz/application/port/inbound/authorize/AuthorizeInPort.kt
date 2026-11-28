package io.telos.portal.authz.application.port.inbound.authorize

import io.telos.portal.authz.domain.model.Decision

/** 요청마다의 인가 판정 (PEP 가 부른다, design.md §3.13.4). 판정은 모두 감사 기록에 남는다 */
interface AuthorizeInPort {
    /**
     * 허용·거부와 사유를 돌려준다. OTHER_TEAM 이면 API 는 404, 그 밖의 거부는 403 으로 답한다.
     * action·resource 형식이 틀리면 InvalidResourceException (이 경우도 감사 기록에 남는다)
     */
    fun authorize(query: AuthorizeQuery): Decision

    /**
     * authorize 와 같이 판정하고 기록한 뒤, 허용이 아니면 예외로 끝낸다. 도메인 모듈 API 가 요청 처리 앞에서 부른다.
     * OTHER_TEAM 이면 ResourceNotFoundException(404), 그 밖의 거부는 ForbiddenResourceException(403),
     * 형식이 틀리면 InvalidResourceException(400)
     */
    fun require(query: AuthorizeQuery)
}
