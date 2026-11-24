package io.telos.portal.delivery.adapter.event.restIn

import io.telos.portal.delivery.DeliveryEnabled
import io.telos.portal.delivery.application.port.inbound.refresh.DeliveryEvent
import io.telos.portal.delivery.application.port.inbound.refresh.RefreshDeliveryInPort
import io.telos.portal.delivery.domain.exception.EventsDisabledException
import org.springframework.beans.factory.ObjectProvider
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

/**
 * 도구 이벤트 수신 (기계 API, 5-5 P4). 인증은 실행 모듈 보안 체인이 출처마다 따로인 토큰으로 한다(/hooks 아래, 세션·CSRF 없음).
 * 받으면 그 앱을 바로 다시 조회하고 204 로 답한다(결과를 알리지 않는다). 주기 조회가 꺼져 있으면 503 EVENTS_DISABLED
 */
@RestController
@RequestMapping("/hooks/delivery")
@DeliveryEnabled
class DeliveryEventController(
    private val refresh: ObjectProvider<RefreshDeliveryInPort>,
) {
    @PostMapping("/ci-engine")
    fun ciEngine(
        @RequestBody body: CiEngineEventRequest,
    ): ResponseEntity<Void> = accept(DeliveryEvent.CiJob(body.job))

    @PostMapping("/gitops-cd")
    fun gitopsCd(
        @RequestBody body: GitOpsCdEventRequest,
    ): ResponseEntity<Void> = accept(DeliveryEvent.GitOpsApplication(body.application))

    private fun accept(event: DeliveryEvent): ResponseEntity<Void> {
        val port = refresh.ifAvailable ?: throw EventsDisabledException()
        port.refresh(event)
        return ResponseEntity.noContent().build()
    }
}
