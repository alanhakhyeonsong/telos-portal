package io.telos.portal.delivery.application.port.inbound.poll

/**
 * 도구의 실제 상태로 배포 기록을 맞춘다 (design.md §3.11.3: 이벤트는 빠른 갱신용이고 조회 결과가 정답이다). 스케줄러가 부른다.
 * 앱 하나가 실패해도 다른 앱은 계속한다. 대상 목록(GitOps 도구 조회) 자체가 실패하면 그 예외로 끝난다
 */
interface PollDeliveriesInPort {
    /** 이번 조회의 대상 수, 바뀐 기록 수, 앱별 실패 요약 */
    fun poll(): PollReport
}
