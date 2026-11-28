package io.telos.portal.delivery.application.port.inbound.refresh

/**
 * 도구 이벤트(Jenkins 빌드, Argo CD 동기화)를 받아 그 앱 하나를 바로 다시 조회한다 (design.md §3.11.3, 5-5 P4).
 * 이벤트 본문의 상태는 쓰지 않는다. 상태는 앞으로만 가서, 꾸민 이벤트를 그대로 반영하면 잘못된 상태가 영구히 남기 때문이다.
 * 이벤트는 "이 앱을 지금 조회하라"는 신호이고 대상(팀·앱·환경)은 Job 경로와 Application 이름에서 다시 계산한다
 */
interface RefreshDeliveryInPort {
    /**
     * 대상을 찾아 조회했으면 REFRESHED, 같은 대상을 이미 조회 중이면 COALESCED(주기 조회가 뒤따라 맞춘다),
     * 대상이 아니면(배포 브랜치가 아닌 Job, 테넌트 앱이 아닌 Application, 없는 앱) IGNORED.
     * 식별자 형식이 틀리면 InvalidIdentifierException, 도구 호출이 실패하면 ToolApiFailedException(502, 실패한 도구의 역할 이름)
     */
    fun refresh(event: DeliveryEvent): RefreshOutcome
}
