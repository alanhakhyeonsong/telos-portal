package io.telos.portal.delivery.application.port.inbound.poll

import io.telos.portal.delivery.domain.model.DeliveryScope

data class PollReport(
    val targets: Int,
    val changed: Int,
    val failures: List<PollFailure>,
)

/** 앱 하나의 조회 실패. summary 는 메서드·경로·HTTP 상태나 예외 클래스 이름뿐이다 (ToolFailures) */
data class PollFailure(
    val scope: DeliveryScope,
    val summary: String,
)
