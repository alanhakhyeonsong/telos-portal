package io.telos.portal.delivery.application.port.inbound.observe

/** 배포 기록에 관찰 하나를 반영한다. 도구 이벤트 수신기와 주기 조회가 부른다 (5-5 P4) */
interface ObserveDeliveryInPort {
    /**
     * 기록이 없으면 열고(CREATED), 있으면 앞으로 보낸다(ADVANCED). 되돌리거나 관계없는 관찰, 동기화 관찰로 새 기록을 열려는 경우는 IGNORED.
     * 같은 기록을 동시에 고치는 갱신이 재시도 안에 풀리지 않으면 ConcurrentUpdateException
     */
    fun observe(command: ObserveDeliveryCommand): ObserveOutcome
}
