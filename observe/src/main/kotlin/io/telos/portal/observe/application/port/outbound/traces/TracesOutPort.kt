package io.telos.portal.observe.application.port.outbound.traces

import io.telos.portal.observe.domain.model.TimeRange
import io.telos.portal.observe.domain.model.TraceId

/** 트레이스 저장소 조회 (Tempo). TraceQL 은 도메인 규칙으로 서버가 만든다 */
interface TracesOutPort {
    /** 기간 안 트레이스 요약. 실패는 ToolApiFailedException, 동시 상한은 ToolsBusyException */
    fun search(
        traceql: String,
        range: TimeRange,
        limit: Int,
    ): List<TraceSummaryRecord>

    /** 트레이스 하나의 모든 스팬. 없으면 null. 실패는 search 와 같다 */
    fun trace(id: TraceId): List<SpanRecord>?
}
