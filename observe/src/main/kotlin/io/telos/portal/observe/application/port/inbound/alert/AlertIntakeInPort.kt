package io.telos.portal.observe.application.port.inbound.alert

/**
 * 알림 수신 (계획 portal-observe-mgmt-delivery B3). Alertmanager 가 웹훅으로 보낸 알림을 저장한다.
 * 같은 알림(fingerprint + startsAt)의 재전송·해소 통지는 덮어쓴다(멱등). 형식이 틀린 알림은 건너뛰고 나머지는 저장한다
 * (Alertmanager 는 2xx 가 아니면 묶음 전체를 다시 보내므로 한 건 때문에 전체를 거부하지 않는다)
 */
interface AlertIntakeInPort {
    /** 저장·건너뜀 수. 저장소 실패는 예외 그대로 (Alertmanager 가 다시 보낸다) */
    fun receive(command: ReceiveAlertsCommand): AlertIntakeResult
}
