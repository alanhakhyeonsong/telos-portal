package io.telos.portal.observe.application.port.outbound.metrics

import io.telos.portal.observe.domain.model.TimeRange
import java.time.Instant

/** 지표 저장소 조회 (Prometheus). 질의문은 도메인(Panel)이 만든 고정 템플릿뿐이다 */
interface MetricsOutPort {
    /** 구간 질의. 값이 없으면 빈 목록. 백엔드 실패는 ToolApiFailedException, 동시 상한은 ToolsBusyException */
    fun range(
        promql: String,
        range: TimeRange,
    ): List<MetricSeries>

    /** 한 시각의 값. 값이 없으면 빈 목록. 실패는 range 와 같다 */
    fun instant(
        promql: String,
        at: Instant,
    ): List<MetricSample>
}
