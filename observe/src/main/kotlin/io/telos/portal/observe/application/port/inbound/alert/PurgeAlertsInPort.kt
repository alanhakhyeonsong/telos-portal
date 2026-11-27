package io.telos.portal.observe.application.port.inbound.alert

/**
 * 보관 기간(30일, 관측 저장소 보관과 같다, 결정 M4)이 지난 알림을 지운다. 기준은 마지막으로 받은 시각이다
 * (울리는 중인 알림은 Alertmanager 가 반복 주기마다 다시 보내 남는다). 스케줄러가 하루 한 번 부른다
 */
interface PurgeAlertsInPort {
    /** 지운 알림 수 */
    fun purge(): Int
}
