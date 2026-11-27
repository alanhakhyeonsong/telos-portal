package io.telos.portal.observe.domain.model

/** 패널 종류. 앱 패널은 앱이 http_server_requests_seconds_* 를 낼 때만 값이 있다 */
enum class PanelKind { APP, RESOURCE }

/** 패널 하나의 질의 하나. 계열 이름은 legendLabel 값(예: pod)이거나 고정 이름이다 */
data class PanelQuery(
    val name: String,
    val promql: String,
    val legendLabel: String?,
)

/**
 * 고정 패널 (계획서 "패널과 질의 템플릿", 2026-11-27 두 클러스터 지표 실측). 사용자는 패널 ID 만 고른다.
 * 범위 라벨 S 는 서버가 붙이고, 앱 지표는 프로브 URI 를 뺀다(portal-api 는 관측에서 이미 뺐고 다른 앱도 같게 본다)
 */
enum class Panel(
    val id: String,
    val title: String,
    val unit: String,
    val kind: PanelKind,
) {
    REQUESTS("requests", "요청 수", "req/s", PanelKind.APP),
    ERROR_RATE("error-rate", "5xx 비율", "ratio", PanelKind.APP),
    LATENCY("latency", "지연", "s", PanelKind.APP),
    CPU("cpu", "CPU", "cores", PanelKind.RESOURCE),
    MEMORY("memory", "메모리", "bytes", PanelKind.RESOURCE),
    RESTARTS("restarts", "재시작", "count", PanelKind.RESOURCE),
    ;

    /** r 은 rate·increase 범위(초) */
    fun queries(
        scope: ObserveScope,
        r: Long,
    ): List<PanelQuery> {
        val s = selector(scope)
        val http = "http_server_requests_seconds"
        return when (this) {
            REQUESTS -> listOf(PanelQuery("outcome", "sum by (outcome) (rate(${http}_count{$s,$NO_PROBE}[${r}s]))", "outcome"))
            ERROR_RATE ->
                listOf(
                    PanelQuery(
                        "5xx",
                        "sum(rate(${http}_count{$s,$NO_PROBE,status=~\"5..\"}[${r}s])) / sum(rate(${http}_count{$s,$NO_PROBE}[${r}s]))",
                        null,
                    ),
                )
            // p95 는 앱이 히스토그램 버킷을 낼 때만 값이 있다(Micrometer 기본은 +Inf 버킷 하나라 NaN, 2026-11-27 실측). 평균은 늘 있다
            LATENCY ->
                listOf(
                    PanelQuery("p95", "histogram_quantile(0.95, sum by (le) (rate(${http}_bucket{$s,$NO_PROBE}[${r}s])))", null),
                    PanelQuery("avg", "sum(rate(${http}_sum{$s,$NO_PROBE}[${r}s])) / sum(rate(${http}_count{$s,$NO_PROBE}[${r}s]))", null),
                )
            CPU ->
                listOf(
                    PanelQuery("pod", "sum by (pod) (rate(container_cpu_usage_seconds_total{$s,container!=\"\"}[${r}s]))", "pod"),
                    PanelQuery("requests", "sum(kube_pod_container_resource_requests{$s,resource=\"cpu\"})", null),
                    PanelQuery("limits", "sum(kube_pod_container_resource_limits{$s,resource=\"cpu\"})", null),
                )
            MEMORY ->
                listOf(
                    PanelQuery("pod", "sum by (pod) (container_memory_working_set_bytes{$s,container!=\"\"})", "pod"),
                    PanelQuery("requests", "sum(kube_pod_container_resource_requests{$s,resource=\"memory\"})", null),
                    PanelQuery("limits", "sum(kube_pod_container_resource_limits{$s,resource=\"memory\"})", null),
                )
            RESTARTS -> listOf(PanelQuery("pod", "sum by (pod) (increase(kube_pod_container_status_restarts_total{$s}[${r}s]))", "pod"))
        }
    }

    companion object {
        private const val NO_PROBE = "uri!~\"/healthz|/readyz\""

        fun byId(id: String): Panel? = entries.firstOrNull { it.id == id }

        /** 범위 라벨. 값은 검증된 VO(소문자·숫자·-)라 PromQL 문자열 안에서 이스케이프할 문자가 없다 */
        fun selector(scope: ObserveScope): String = "cluster=\"${scope.environment}\",namespace=\"${scope.namespace}\""

        /** 앱 지표가 있는지 (최근 1시간 안에 한 번이라도) */
        fun appMetricsProbe(scope: ObserveScope): String =
            "count(last_over_time(http_server_requests_seconds_count{${selector(scope)}}[1h]))"
    }
}
