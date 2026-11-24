package io.telos.portal.delivery.application.port.inbound.observe

import io.telos.portal.delivery.domain.model.DeliveryKey
import io.telos.portal.delivery.domain.model.DeliveryObservation

/** 관찰 반영 명령. 키(테넌트·앱)는 수신기가 이벤트 본문이 아니라 Job 경로·Application 이름에서 다시 계산한 값이다 */
data class ObserveDeliveryCommand(
    val key: DeliveryKey,
    val observation: DeliveryObservation,
)

enum class ObserveOutcome { CREATED, ADVANCED, IGNORED }
