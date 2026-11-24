package io.telos.portal.delivery.application.service

import io.telos.portal.delivery.DeliveryEnabled
import io.telos.portal.delivery.application.port.inbound.observe.ObserveDeliveryCommand
import io.telos.portal.delivery.application.port.inbound.observe.ObserveDeliveryInPort
import io.telos.portal.delivery.application.port.inbound.observe.ObserveOutcome
import io.telos.portal.delivery.application.service.support.DeliveryRecorder
import org.springframework.stereotype.Service

/** 관찰 반영 (design.md §3.11.3). 도구 이벤트 수신기가 부른다. 반영 규칙은 DeliveryRecorder 와 DeliveryRecord 에 있다 */
@Service
@DeliveryEnabled
class ObserveDeliveryUseCase(
    private val recorder: DeliveryRecorder,
) : ObserveDeliveryInPort {
    override fun observe(command: ObserveDeliveryCommand): ObserveOutcome = recorder.record(command.key, command.observation)
}
