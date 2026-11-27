package io.telos.portal.common.tempo

import io.telos.portal.common.http.JsonHttp
import tools.jackson.databind.JsonNode
import java.time.Duration
import java.time.Instant
import java.util.Base64

/**
 * Tempo HTTP API 조회 클라이언트 (읽기 전용, 인증 없음, 클러스터 내부 주소).
 * 트레이스 본문(/api/v2/traces)은 OTLP JSON 이라 id 가 base64 로 온다. 소문자 16진수로 바꿔 돌려준다
 */
class TempoClient(
    baseUrl: String,
    timeout: Duration = Duration.ofSeconds(DEFAULT_TIMEOUT_SECONDS),
) {
    private val http = JsonHttp(baseUrl, timeout = timeout)

    /** TraceQL 검색. start, end 는 epoch 초로 보낸다 */
    fun search(
        traceql: String,
        start: Instant,
        end: Instant,
        limit: Int,
    ): List<TempoTraceSummary> =
        http
            .send(
                "GET",
                "/api/search?q=${JsonHttp.encode(traceql)}&start=${start.epochSecond}&end=${end.epochSecond}&limit=$limit",
            ).json()
            .path("traces")
            .values()
            .map { t ->
                TempoTraceSummary(
                    traceId =
                        t
                            .path("traceID")
                            .asString()
                            .lowercase()
                            .padStart(TRACE_ID_LENGTH, '0'),
                    rootServiceName = t.text("rootServiceName"),
                    rootTraceName = t.text("rootTraceName"),
                    startNanos = t.path("startTimeUnixNano").asString("0").toLong(),
                    durationMs = t.path("durationMs").takeIf { it.isNumber }?.asLong(),
                )
            }

    /** 트레이스 하나. Tempo 에 없으면(404) null. traceId 는 소문자 32자리 16진수여야 한다 */
    fun trace(traceId: String): TempoTrace? {
        require(TRACE_ID.matches(traceId)) { "traceId 는 소문자 32자리 16진수여야 한다" }
        val r = http.send("GET", "/api/v2/traces/$traceId", accept = setOf(NOT_FOUND))
        if (r.status == NOT_FOUND) return null
        val spans =
            r
                .json()
                .path("trace")
                .path("resourceSpans")
                .values()
                .flatMap { rs ->
                    val resource = attributes(rs.path("resource").path("attributes"))
                    rs.path("scopeSpans").values().flatMap { it.path("spans").values().map { s -> toSpan(s, resource) } }
                }
        return TempoTrace(spans)
    }

    private fun toSpan(
        s: JsonNode,
        resource: Map<String, String>,
    ) = TempoSpan(
        traceId = hex(s.path("traceId").asString("")),
        spanId = hex(s.path("spanId").asString("")),
        parentSpanId = hex(s.path("parentSpanId").asString("")).ifEmpty { null },
        name = s.path("name").asString(""),
        kind = s.text("kind"),
        startNanos = s.path("startTimeUnixNano").asString("0").toLong(),
        endNanos = s.path("endTimeUnixNano").asString("0").toLong(),
        error = s.path("status").path("code").asString("") == STATUS_CODE_ERROR,
        resource = resource,
        attributes = attributes(s.path("attributes")),
    )

    private fun attributes(list: JsonNode): Map<String, String> =
        list.values().associate {
            it.path("key").asString() to
                render(it.path("value"))
        }

    /** AnyValue 는 stringValue, intValue 같은 단일 필드 객체다. 스칼라는 값만, 배열·맵은 JSON 문자열로 둔다 */
    private fun render(value: JsonNode): String {
        val (_, v) = value.properties().firstOrNull() ?: return ""
        return if (v.isContainer) v.toString() else v.asString()
    }

    private fun hex(base64: String): String = Base64.getDecoder().decode(base64).joinToString("") { "%02x".format(it) }

    private fun JsonNode.text(field: String): String? = path(field).takeUnless { it.isNull || it.isMissingNode }?.asString()

    private companion object {
        const val DEFAULT_TIMEOUT_SECONDS = 10L
        const val TRACE_ID_LENGTH = 32
        const val NOT_FOUND = 404
        const val STATUS_CODE_ERROR = "STATUS_CODE_ERROR"
        val TRACE_ID = Regex("[0-9a-f]{32}")
    }
}
