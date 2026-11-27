package io.telos.portal.observe.application.service

import io.telos.portal.observe.ObserveQueryEnabled
import io.telos.portal.observe.application.port.inbound.metrics.MetricQuery
import io.telos.portal.observe.application.port.inbound.metrics.ObserveMetricsInPort
import io.telos.portal.observe.application.port.inbound.metrics.PanelAvailability
import io.telos.portal.observe.application.port.inbound.metrics.PanelResult
import io.telos.portal.observe.application.port.inbound.metrics.SeriesResult
import io.telos.portal.observe.application.port.outbound.metrics.MetricsOutPort
import io.telos.portal.observe.domain.exception.PanelNotFoundException
import io.telos.portal.observe.domain.model.ObserveScope
import io.telos.portal.observe.domain.model.Panel
import io.telos.portal.observe.domain.model.PanelKind
import org.springframework.stereotype.Service
import java.time.Clock

/** 앱 지표 패널. 질의는 고정 템플릿(Panel)이고 범위 라벨은 scope 에서만 온다 */
@Service
@ObserveQueryEnabled
class ObserveMetricsUseCase(
    private val metrics: MetricsOutPort,
    private val clock: Clock = Clock.systemUTC(),
) : ObserveMetricsInPort {
    override fun panels(scope: ObserveScope): List<PanelAvailability> {
        val appMetrics = metrics.instant(Panel.appMetricsProbe(scope), clock.instant()).any { (it.value ?: 0.0) > 0.0 }
        return Panel.entries.map { p ->
            val available = p.kind == PanelKind.RESOURCE || appMetrics
            PanelAvailability(p, available, if (available) null else APP_METRICS_ABSENT)
        }
    }

    override fun metric(query: MetricQuery): PanelResult {
        val panel = Panel.byId(query.panelId) ?: throw PanelNotFoundException()
        val series =
            panel.queries(query.scope, query.range.rateWindowSeconds).flatMap { q ->
                metrics.range(q.promql, query.range).map { s ->
                    SeriesResult(q.legendLabel?.let { s.labels[it] } ?: q.name, s.points.map { it.epochSecond to it.value })
                }
            }
        return PanelResult(panel, query.range.stepSeconds, series)
    }

    companion object {
        const val APP_METRICS_ABSENT = "APP_METRICS_ABSENT"
    }
}
