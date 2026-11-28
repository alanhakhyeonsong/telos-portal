package io.telos.portal.delivery.application.port.inbound.app

/** 앱 목록 (화면 "앱 목록", design.md §3.13.5). 인가 판정은 부르는 쪽이 query.visible 로 넘긴다 */
interface ListAppsInPort {
    /**
     * 테넌트 앱(팀·앱마다 하나, 환경별 동기화 상태 포함)을 팀·앱 이름 오름차순으로 준다. 보이는 환경이 하나도 없는 앱은 뺀다.
     * GitOps 도구 호출이 실패하면 ToolApiFailedException(502, 역할 gitops-cd)
     */
    fun list(query: ListAppsQuery): AppPageResult
}
