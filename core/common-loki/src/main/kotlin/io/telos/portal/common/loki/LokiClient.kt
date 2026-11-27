package io.telos.portal.common.loki

import io.telos.portal.common.http.JsonHttp
import tools.jackson.databind.JsonNode
import java.time.Duration

/**
 * Loki HTTP API 조회 클라이언트 (읽기 전용, 인증 없음, 클러스터 내부 주소).
 * `X-Loki-Response-Encoding-Flags: categorize-labels` 를 보내 각 값을 `[ns, 줄, {structuredMetadata, parsed}]` 로 받는다.
 * 세 번째 원소는 없거나 null 일 수 있다
 */
class LokiClient(
    baseUrl: String,
    timeout: Duration = Duration.ofSeconds(DEFAULT_TIMEOUT_SECONDS),
) {
    private val http = JsonHttp(baseUrl, timeout = timeout)

    /**
     * 범위 질의. startNanos, endNanos 는 나노초 epoch 다.
     * 모든 스트림의 줄을 합쳐 시각순으로 정렬한다 (backward 면 내림차순, 아니면 오름차순, 같은 시각은 응답 순서를 유지)
     */
    fun queryRange(
        query: String,
        startNanos: Long,
        endNanos: Long,
        limit: Int,
        backward: Boolean = true,
    ): List<LokiEntry> {
        val direction = if (backward) "backward" else "forward"
        val path =
            "/loki/api/v1/query_range?query=${JsonHttp.encode(query)}&start=$startNanos&end=$endNanos" +
                "&limit=$limit&direction=$direction"
        val entries =
            http
                .send("GET", path, extra = mapOf(ENCODING_FLAGS_HEADER to CATEGORIZE_LABELS))
                .json()
                .path("data")
                .path("result")
                .values()
                .flatMap(::toEntries)
        return if (backward) entries.sortedByDescending { it.timestampNanos } else entries.sortedBy { it.timestampNanos }
    }

    private fun toEntries(result: JsonNode): List<LokiEntry> {
        val stream = result.path("stream").properties().associate { (k, v) -> k to v.asString() }
        return result.path("values").values().map { v ->
            val extra = v.path(2)
            LokiEntry(
                timestampNanos = v[0].asString().toLong(),
                line = v[1].asString(),
                stream = stream,
                metadata = strings(extra.path("parsed")) + strings(extra.path("structuredMetadata")),
            )
        }
    }

    private fun strings(node: JsonNode): Map<String, String> = node.properties().associate { (k, v) -> k to v.asString() }

    private companion object {
        const val DEFAULT_TIMEOUT_SECONDS = 10L
        const val ENCODING_FLAGS_HEADER = "X-Loki-Response-Encoding-Flags"
        const val CATEGORIZE_LABELS = "categorize-labels"
    }
}
