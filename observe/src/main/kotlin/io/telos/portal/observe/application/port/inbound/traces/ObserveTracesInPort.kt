package io.telos.portal.observe.application.port.inbound.traces

import io.telos.portal.observe.domain.model.ObserveScope
import io.telos.portal.observe.domain.model.TraceId

/**
 * 앱 트레이스 (계획 portal-observe-mgmt-delivery C-8). 범위는 resource 속성 cluster·namespace 다(2026-11-27 Tempo 실측).
 * 인가(observe:ReadTraces)는 들어오는 어댑터가 먼저 한다
 */
interface ObserveTracesInPort {
    /** 최근 것부터 최대 limit. 백엔드 실패는 ToolApiFailedException */
    fun list(query: TraceListQuery): List<TraceSummary>

    /** 범위 안 스팬이 하나도 없으면(없는 트레이스 포함) TraceNotFoundException */
    fun detail(
        scope: ObserveScope,
        id: TraceId,
    ): TraceDetail
}
