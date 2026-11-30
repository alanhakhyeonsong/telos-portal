package io.telos.portal.delivery.application.port.inbound.strategy

/**
 * 점진 → 롤링 전환 2단계 (계획서 핵심 로직 1-5, ADR 0035 실측 8·9). 배포 주기 조회 스케줄러가 부른다.
 * 상태의 원본은 Git 의 values-strategy.yaml(detach: true)이라 포털이 재시작해도 이어 간다. 앱 하나가 실패해도 다른 앱은 계속한다
 */
interface ContinueStrategySwitchInPort {
    /** 2단계를 쓴 앱 수와 10분 넘게 멈춘 앱 수. 대상 목록(GitOps 도구 조회) 자체가 실패하면 그 예외로 끝난다 */
    fun continueSwitches(): StrategySwitchReport
}
