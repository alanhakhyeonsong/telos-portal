package io.telos.portal.observe.adapter.metrics.prometheusOut

import io.telos.portal.common.prometheus.PrometheusClient
import io.telos.portal.observe.ObserveQueryEnabled
import io.telos.portal.observe.adapter.common.support.BackendCalls
import io.telos.portal.observe.application.port.outbound.metrics.MetricPoint
import io.telos.portal.observe.application.port.outbound.metrics.MetricSample
import io.telos.portal.observe.application.port.outbound.metrics.MetricSeries
import io.telos.portal.observe.application.port.outbound.metrics.MetricsOutPort
import io.telos.portal.observe.domain.model.TimeRange
import org.springframework.stereotype.Component
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap

/**
 * Prometheus 조회. 구간 질의 결과는 30초 동안 메모리에 둔다(계획 C-10). 키는 질의문·기간·step 이고 질의문에 범위 라벨이 들어 있어
 * 사용자와 관계없이 같은 범위·패널·기간이면 같다(인가는 캐시 앞에서 이미 끝났다). 항목 수 상한을 넘으면 오래된 것부터 버린다
 */
@Component
@ObserveQueryEnabled
class PrometheusMetricsAdapter(
    private val client: PrometheusClient,
    private val clock: Clock = Clock.systemUTC(),
) : MetricsOutPort {
    private val calls = BackendCalls()
    private val cache = ConcurrentHashMap<String, Cached>()

    override fun range(
        promql: String,
        range: TimeRange,
    ): List<MetricSeries> {
        val key = "${range.from.epochSecond}|${range.to.epochSecond}|${range.stepSeconds}|$promql"
        val now = clock.instant()
        cache[key]?.takeIf { it.expiresAt.isAfter(now) }?.let { return it.series }
        val series =
            calls.call { client.queryRange(promql, range.from, range.to, range.stepSeconds) }.map { s ->
                MetricSeries(s.labels, s.points.map { MetricPoint(it.epochSecond, it.value) })
            }
        if (cache.size >= MAX_ENTRIES) evict(now)
        cache[key] = Cached(series, now.plus(TTL))
        return series
    }

    override fun instant(
        promql: String,
        at: Instant,
    ): List<MetricSample> = calls.call { client.query(promql, at) }.map { MetricSample(it.labels, it.value) }

    private fun evict(now: Instant) {
        cache.entries.removeIf { !it.value.expiresAt.isAfter(now) }
        if (cache.size >= MAX_ENTRIES) cache.clear()
    }

    private class Cached(
        val series: List<MetricSeries>,
        val expiresAt: Instant,
    )

    private companion object {
        val TTL: Duration = Duration.ofSeconds(30)
        const val MAX_ENTRIES = 500
    }
}
