package io.telos.portal.observe.adapter.observe.restIn

import io.telos.portal.observe.application.port.inbound.comparison.ComparisonResult
import io.telos.portal.observe.application.port.inbound.logs.LogLine
import io.telos.portal.observe.application.port.inbound.metrics.PanelAvailability
import io.telos.portal.observe.application.port.inbound.metrics.PanelResult
import io.telos.portal.observe.application.port.inbound.traces.TraceDetail
import io.telos.portal.observe.application.port.inbound.traces.TraceSummary
import io.telos.portal.observe.application.port.inbound.traces.VisibleSpan
import io.telos.portal.observe.domain.model.Alert
import java.time.Instant

/** 관측 응답 (CLAUDE.md §5-1). 시각은 ISO-8601 UTC, 계열 점은 [epoch 초, 값] (값이 없으면 null) */
data class PanelListResponse(
    val items: List<PanelInfoResponse>,
)

data class PanelInfoResponse(
    val id: String,
    val title: String,
    val unit: String,
    /** APP, RESOURCE */
    val kind: String,
    val available: Boolean,
    /** APP_METRICS_ABSENT. 쓸 수 있으면 null */
    val reason: String?,
) {
    companion object {
        fun from(p: PanelAvailability) =
            PanelInfoResponse(p.panel.id, p.panel.title, p.panel.unit, p.panel.kind.name, p.available, p.reason)
    }
}

data class MetricResponse(
    val panel: String,
    val unit: String,
    val stepSeconds: Long,
    val series: List<MetricSeriesResponse>,
) {
    companion object {
        fun from(r: PanelResult) =
            MetricResponse(
                r.panel.id,
                r.panel.unit,
                r.stepSeconds,
                r.series.map { s -> MetricSeriesResponse(s.name, s.points.map { (t, v) -> listOf(t.toDouble(), v) }) },
            )
    }
}

data class MetricSeriesResponse(
    val name: String,
    /** [epoch 초, 값] */
    val points: List<List<Double?>>,
)

data class ComparisonResponse(
    val deployedAt: Instant,
    val windowMinutes: Long,
    val afterComplete: Boolean,
    val signals: List<SignalResponse>,
    val alerts: List<AlertResponse>,
) {
    companion object {
        fun from(r: ComparisonResult) =
            ComparisonResponse(
                r.deployedAt,
                r.window.toMinutes(),
                r.afterComplete,
                r.signals.map { SignalResponse(it.id, it.unit, it.before, it.after) },
                r.alerts.map(AlertResponse::from),
            )
    }
}

data class SignalResponse(
    val id: String,
    val unit: String,
    val before: Double?,
    val after: Double?,
)

data class LogLineResponse(
    /** 나노초 정밀도 ISO-8601 */
    val time: Instant,
    val pod: String?,
    val container: String?,
    val level: String?,
    val traceId: String?,
    val message: String,
    val truncated: Boolean,
) {
    companion object {
        private const val NANOS = 1_000_000_000L

        fun from(l: LogLine) =
            LogLineResponse(
                Instant.ofEpochSecond(l.timestampNanos / NANOS, l.timestampNanos % NANOS),
                l.pod,
                l.container,
                l.level,
                l.traceId,
                l.message,
                l.truncated,
            )
    }
}

data class TraceListResponse(
    val items: List<TraceSummaryResponse>,
)

data class TraceSummaryResponse(
    val traceId: String,
    val rootName: String?,
    val start: Instant,
    val durationMs: Long?,
) {
    companion object {
        fun from(t: TraceSummary) = TraceSummaryResponse(t.traceId, t.rootName, instant(t.startNanos), t.durationMs)
    }
}

data class TraceResponse(
    val traceId: String,
    val spans: List<SpanResponse>,
    /** 범위 밖(다른 팀·도구) 스팬 수. 내용은 보이지 않는다 */
    val hiddenSpans: Int,
) {
    companion object {
        fun from(t: TraceDetail) = TraceResponse(t.traceId, t.spans.map(SpanResponse::from), t.hiddenSpans)
    }
}

data class SpanResponse(
    val spanId: String,
    val parentSpanId: String?,
    val name: String,
    val service: String?,
    val start: Instant,
    val durationMs: Double,
    val error: Boolean,
    val attributes: Map<String, String>,
) {
    companion object {
        private const val NANOS_PER_MS = 1_000_000.0

        fun from(s: VisibleSpan) =
            SpanResponse(
                s.spanId,
                s.parentSpanId,
                s.name,
                s.service,
                instant(s.startNanos),
                (s.endNanos - s.startNanos) / NANOS_PER_MS,
                s.error,
                s.attributes,
            )
    }
}

data class AlertResponse(
    val fingerprint: String,
    val alertname: String,
    val severity: String?,
    /** FIRING, RESOLVED */
    val state: String,
    val startsAt: Instant,
    val endsAt: Instant?,
    val summary: String?,
    val cluster: String?,
    val namespace: String?,
) {
    companion object {
        fun from(a: Alert) =
            AlertResponse(
                a.key.fingerprint,
                a.alertname,
                a.severity,
                a.status.name,
                a.key.startsAt,
                a.endsAt,
                a.summary,
                a.cluster,
                a.namespace,
            )
    }
}

private fun instant(nanos: Long): Instant = Instant.ofEpochSecond(nanos / 1_000_000_000L, nanos % 1_000_000_000L)
