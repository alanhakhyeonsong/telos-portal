package io.telos.portal.common.prometheus

import io.telos.portal.common.http.JsonHttp
import tools.jackson.databind.JsonNode
import java.time.Duration
import java.time.Instant

/**
 * Prometheus HTTP API 조회 클라이언트 (읽기 전용, 인증 없음, 클러스터 내부 주소).
 * 잘못된 질의는 HTTP 400/422 와 `{"status":"error","error":"..."}` 로 오며, 오류 문구에 질의 일부가 섞일 수 있어
 * 본문을 읽지 않고 상태만 ToolApiException 으로 올린다
 */
class PrometheusClient(
    baseUrl: String,
    timeout: Duration = Duration.ofSeconds(DEFAULT_TIMEOUT_SECONDS),
) {
    private val http = JsonHttp(baseUrl, timeout = timeout)

    /** 범위 질의. start, end 는 epoch 초, step 은 초 단위로 보낸다 */
    fun queryRange(
        query: String,
        start: Instant,
        end: Instant,
        stepSeconds: Long,
    ): List<PromSeries> =
        result(
            "/api/v1/query_range" +
                "?query=${JsonHttp.encode(query)}&start=${start.epochSecond}&end=${end.epochSecond}&step=$stepSeconds",
        ).map { s ->
            PromSeries(
                labels = labels(s),
                points = s.path("values").values().map { PromPoint(it[0].asLong(), toValue(it[1])) },
            )
        }

    /** 즉시 질의. time 은 epoch 초로 보낸다 */
    fun query(
        query: String,
        time: Instant,
    ): List<PromSample> =
        result("/api/v1/query?query=${JsonHttp.encode(query)}&time=${time.epochSecond}").map { s ->
            PromSample(labels(s), s.path("value").let { if (it.isMissingNode || it.size() < 2) null else toValue(it[1]) })
        }

    private fun result(path: String): List<JsonNode> =
        http
            .send("GET", path)
            .json()
            .path("data")
            .path("result")
            .values()
            .toList()

    private fun labels(series: JsonNode): Map<String, String> = series.path("metric").properties().associate { (k, v) -> k to v.asString() }

    private fun toValue(node: JsonNode): Double? = node.asString("").toDoubleOrNull()?.takeIf { it.isFinite() }

    private companion object {
        const val DEFAULT_TIMEOUT_SECONDS = 10L
    }
}
