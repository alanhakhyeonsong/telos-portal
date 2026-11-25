package io.telos.portal.provisioner.application.port.outbound.identity

/** 팀 그룹 (design.md §3.13, D1). 1차 구현은 Keycloak. 시스템 그룹은 도구 권한으로 막혀 보이지 않는다. */
interface IdentityOutPort {
    /** 최상위 그룹을 이름으로 찾는다. 없으면 null */
    fun findGroup(name: String): TeamGroup?

    /** 최상위 그룹을 만든다. 호출자가 findGroup 으로 없음을 먼저 확인한다 */
    fun createGroup(
        name: String,
        description: String,
    ): TeamGroup

    /** 그룹 설명(테넌트 표시 이름)만 바꾼다 */
    fun updateGroupDescription(
        group: TeamGroup,
        description: String,
    )

    /**
     * 사용자(ID)를 그룹에 넣는다. 이미 소속이면 아무것도 바뀌지 않는다(멱등).
     * 프로비저너 신원은 사용자·구성원을 읽지 못하므로 현재 소속을 확인하지 않고 넣는다. 도구 호출 실패는 ToolApiException
     */
    fun addMember(
        group: TeamGroup,
        userId: String,
    )
}
