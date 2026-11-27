package io.telos.portal.observe.application.port.inbound.metrics

import io.telos.portal.observe.domain.model.ObserveScope
import io.telos.portal.observe.domain.model.Panel
import io.telos.portal.observe.domain.model.TimeRange

/** 화면이 그릴 패널 하나. 앱 지표가 없으면 앱 패널은 available=false, reason=APP_METRICS_ABSENT */
data class PanelAvailability(
    val panel: Panel,
    val available: Boolean,
    val reason: String?,
)

data class MetricQuery(
    val scope: ObserveScope,
    val panelId: String,
    val range: TimeRange,
)

data class SeriesResult(
    val name: String,
    /** [epochSecond, value] */
    val points: List<Pair<Long, Double?>>,
)

data class PanelResult(
    val panel: Panel,
    val stepSeconds: Long,
    val series: List<SeriesResult>,
)
