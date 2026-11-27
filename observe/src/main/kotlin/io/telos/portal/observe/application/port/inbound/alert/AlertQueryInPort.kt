package io.telos.portal.observe.application.port.inbound.alert

/** 저장된 알림 목록 (최신 startsAt 순, 커서). 인가는 들어오는 어댑터가 먼저 한다(앱: observe:ReadMetrics, 플랫폼: platform:Read) */
interface AlertQueryInPort {
    /** 앱 네임스페이스 알림 */
    fun appAlerts(query: AppAlertQuery): AlertPage

    /** 앱 네임스페이스(app-*)가 아닌 알림 */
    fun platformAlerts(query: PlatformAlertQuery): AlertPage
}
