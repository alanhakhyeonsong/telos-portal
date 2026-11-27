package io.telos.portal.observe.application.service.support

import io.telos.portal.observe.domain.model.ObserveScope
import io.telos.portal.observe.domain.model.Panel
import java.time.Duration

/** 배포 전후 비교 신호 하나. promql 은 구간 길이를 받아 그 구간 끝 시각에 평가할 질의를 만든다 */
class ComparisonSignal(
    val id: String,
    val unit: String,
    val promql: (Duration) -> String,
)

/** 골든 시그널(요청·5xx 비율·p95 지연)과 재시작·CPU·메모리. 범위 라벨은 Panel.selector 와 같다 */
object ComparisonSignals {
    private const val HTTP = "http_server_requests_seconds"
    private const val NO_PROBE = "uri!~\"/healthz|/readyz\""

    fun of(scope: ObserveScope): List<ComparisonSignal> {
        val s = Panel.selector(scope)
        return listOf(
            ComparisonSignal("requests", "req/s") { w -> "sum(rate(${HTTP}_count{$s,$NO_PROBE}[${w.seconds}s]))" },
            ComparisonSignal("error-rate", "ratio") { w ->
                "sum(rate(${HTTP}_count{$s,$NO_PROBE,status=~\"5..\"}[${w.seconds}s])) / sum(rate(${HTTP}_count{$s,$NO_PROBE}[${w.seconds}s]))"
            },
            // p95 가 없으면(히스토그램 버킷 없음, NaN 은 > 0 에서 빠진다) 평균으로 대신한다
            ComparisonSignal("latency", "s") { w ->
                "(histogram_quantile(0.95, sum by (le) (rate(${HTTP}_bucket{$s,$NO_PROBE}[${w.seconds}s]))) > 0)" +
                    " or (sum(rate(${HTTP}_sum{$s,$NO_PROBE}[${w.seconds}s])) / sum(rate(${HTTP}_count{$s,$NO_PROBE}[${w.seconds}s])))"
            },
            ComparisonSignal("restarts", "count") { w -> "sum(increase(kube_pod_container_status_restarts_total{$s}[${w.seconds}s]))" },
            ComparisonSignal("cpu", "cores") { w -> "sum(rate(container_cpu_usage_seconds_total{$s,container!=\"\"}[${w.seconds}s]))" },
            ComparisonSignal("memory", "bytes") { w ->
                "avg_over_time(sum(container_memory_working_set_bytes{$s,container!=\"\"})[${w.seconds}s:1m])"
            },
        )
    }
}
