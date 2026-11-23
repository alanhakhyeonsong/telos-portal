package io.telos.portal.common.http

import tools.jackson.databind.JsonNode
import tools.jackson.databind.ObjectMapper
import tools.jackson.module.kotlin.jacksonObjectMapper
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.charset.StandardCharsets
import java.time.Duration

/**
 * 도구 API 호출 공통 (JDK HttpClient + Jackson). 인증 헤더는 호출마다 공급자에게서 받는다.
 * 오류 메시지에는 메서드·경로·상태만 넣는다. 응답 본문과 헤더는 비밀값이 섞일 수 있어 넣지 않는다.
 */
class JsonHttp(
    private val baseUrl: String,
    private val headers: () -> Map<String, String> = { emptyMap() },
    private val timeout: Duration = Duration.ofSeconds(DEFAULT_TIMEOUT_SECONDS),
    private val client: HttpClient = HttpClient.newBuilder().connectTimeout(timeout).build(),
) {
    val mapper: ObjectMapper = jacksonObjectMapper()

    fun send(
        method: String,
        path: String,
        body: Any? = null,
        contentType: String = JSON,
        accept: Set<Int> = setOf(),
        extra: Map<String, String> = emptyMap(),
    ): HttpResult {
        val payload =
            when (body) {
                null -> HttpRequest.BodyPublishers.noBody()
                is String -> HttpRequest.BodyPublishers.ofString(body)
                else -> HttpRequest.BodyPublishers.ofString(mapper.writeValueAsString(body))
            }
        val builder =
            HttpRequest
                .newBuilder(URI.create(baseUrl.trimEnd('/') + path))
                .timeout(timeout)
                .header("Accept", JSON)
                .method(method, payload)
        if (body != null) builder.header("Content-Type", contentType)
        (headers() + extra).forEach { (k, v) -> builder.header(k, v) }
        val response = client.send(builder.build(), HttpResponse.BodyHandlers.ofString())
        val status = response.statusCode()
        if (status !in SUCCESS && status !in accept) {
            throw ToolApiException(method, path.substringBefore('?'), status)
        }
        return HttpResult(status, response.body(), response.headers().map(), mapper)
    }

    companion object {
        const val JSON = "application/json"
        const val FORM = "application/x-www-form-urlencoded"
        private const val DEFAULT_TIMEOUT_SECONDS = 15L
        private val SUCCESS = 200..299

        fun form(fields: Map<String, String>): String =
            fields.entries.joinToString("&") { (k, v) ->
                URLEncoder.encode(k, StandardCharsets.UTF_8) + "=" + URLEncoder.encode(v, StandardCharsets.UTF_8)
            }

        fun encode(segment: String): String = URLEncoder.encode(segment, StandardCharsets.UTF_8).replace("+", "%20")
    }
}

class HttpResult(
    val status: Int,
    val body: String,
    val headers: Map<String, List<String>>,
    private val mapper: ObjectMapper,
) {
    fun json(): JsonNode = mapper.readTree(body.ifBlank { "null" })

    fun header(name: String): String? =
        headers.entries
            .firstOrNull { it.key.equals(name, ignoreCase = true) }
            ?.value
            ?.firstOrNull()
}

/** 도구 API 실패. 메시지에 본문을 넣지 않는다 */
class ToolApiException(
    val method: String,
    val path: String,
    val status: Int,
) : RuntimeException("$method $path → HTTP $status")
