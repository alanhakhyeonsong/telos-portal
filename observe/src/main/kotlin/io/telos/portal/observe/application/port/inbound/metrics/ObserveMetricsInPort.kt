package io.telos.portal.observe.application.port.inbound.metrics

import io.telos.portal.observe.domain.model.ObserveScope

/** 앱 지표 패널 (계획 portal-observe-mgmt-delivery C-5). 인가(observe:ReadMetrics)는 들어오는 어댑터가 먼저 한다 */
interface ObserveMetricsInPort {
    /** 패널 목록과 쓸 수 있는지. 백엔드 실패는 ToolApiFailedException */
    fun panels(scope: ObserveScope): List<PanelAvailability>

    /** 패널 하나의 계열. 없는 패널은 PanelNotFoundException, 값이 없으면 빈 series. 백엔드 실패는 ToolApiFailedException */
    fun metric(query: MetricQuery): PanelResult
}
