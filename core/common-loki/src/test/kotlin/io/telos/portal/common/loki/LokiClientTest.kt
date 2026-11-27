package io.telos.portal.common.loki

import com.github.tomakehurst.wiremock.WireMockServer
import com.github.tomakehurst.wiremock.client.WireMock.aResponse
import com.github.tomakehurst.wiremock.client.WireMock.equalTo
import com.github.tomakehurst.wiremock.client.WireMock.get
import com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo
import com.github.tomakehurst.wiremock.core.WireMockConfiguration.options
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldNotContain
import io.telos.portal.common.http.ToolApiException
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/** Loki HTTP API 계약 (2026-11-27 실측, categorize-labels 응답 모양) */
class LokiClientTest {
    private val server = WireMockServer(options().dynamicPort())
    private lateinit var client: LokiClient

    @BeforeEach
    fun start() {
        server.start()
        client = LokiClient(server.baseUrl())
    }

    @AfterEach
    fun stop() = server.stop()

    private fun stub(body: String) =
        server.stubFor(
            get(urlPathEqualTo("/loki/api/v1/query_range"))
                .withHeader("X-Loki-Response-Encoding-Flags", equalTo("categorize-labels"))
                .willReturn(aResponse().withBody(body)),
        )

    @Test
    fun `질의 변수는 나노초 epoch 와 방향을 보내고 categorize 헤더를 단다`() {
        server.stubFor(
            get(urlPathEqualTo("/loki/api/v1/query_range"))
                .withHeader("X-Loki-Response-Encoding-Flags", equalTo("categorize-labels"))
                .withQueryParam("query", equalTo("{app=\"x\"} |= \"a b\""))
                .withQueryParam("start", equalTo("1795743000000000000"))
                .withQueryParam("end", equalTo("1795744000000000000"))
                .withQueryParam("limit", equalTo("50"))
                .withQueryParam("direction", equalTo("forward"))
                .willReturn(aResponse().withBody(ONE_STREAM)),
        )
        val r = client.queryRange("{app=\"x\"} |= \"a b\"", 1795743000000000000, 1795744000000000000, 50, backward = false)
        r.size shouldBe 2
    }

    @Test
    fun `기본 방향은 backward 다`() {
        server.stubFor(
            get(urlPathEqualTo("/loki/api/v1/query_range"))
                .withQueryParam("direction", equalTo("backward"))
                .willReturn(aResponse().withBody(EMPTY)),
        )
        client.queryRange("{a=\"b\"}", 1, 2, 10) shouldBe emptyList()
    }

    @Test
    fun `스트림 라벨과 메타데이터를 파싱하고 세 번째 원소가 없거나 null 이어도 빈 메타데이터다`() {
        stub(ONE_STREAM)
        val r = client.queryRange("{app=\"x\"}", 1, 2, 10, backward = false)
        r[0] shouldBe
            LokiEntry(
                1795743140000000001,
                "line-a",
                mapOf("app" to "x", "namespace" to "ns"),
                mapOf("pod" to "pod-a", "level" to "info"),
            )
        r[1].metadata shouldBe emptyMap()
        r[1].line shouldBe "line-b"
    }

    @Test
    fun `structuredMetadata 가 parsed 보다 우선한다`() {
        stub(
            """{"status":"success","data":{"result":[{"stream":{"a":"b"},"values":[
            ["5","l",{"structuredMetadata":{"k":"sm"},"parsed":{"k":"p","only":"p"}}]]}]}}""",
        )
        client.queryRange("{a=\"b\"}", 1, 9, 10).single().metadata shouldBe mapOf("k" to "sm", "only" to "p")
    }

    @Test
    fun `여러 스트림을 합쳐 backward 면 내림차순 forward 면 오름차순이고 같은 시각은 응답 순서를 유지한다`() {
        stub(TWO_STREAMS)
        client.queryRange("{a=\"b\"}", 1, 9, 10).map { it.line } shouldBe listOf("s2-30", "s1-20", "s2-20", "s1-10")
        client.queryRange("{a=\"b\"}", 1, 9, 10, backward = false).map { it.line } shouldBe listOf("s1-10", "s1-20", "s2-20", "s2-30")
    }

    @Test
    fun `오류 상태는 ToolApiException 이고 메시지에 본문이 없다`() {
        server.stubFor(
            get(urlPathEqualTo("/loki/api/v1/query_range")).willReturn(aResponse().withStatus(400).withBody("parse error: secret-text")),
        )
        val e = shouldThrow<ToolApiException> { client.queryRange("{", 1, 2, 10) }
        e.status shouldBe 400
        e.message!! shouldNotContain "secret-text"
    }

    private companion object {
        const val EMPTY = """{"status":"success","data":{"resultType":"streams","result":[]}}"""
        const val ONE_STREAM =
            """{"status":"success","data":{"resultType":"streams","encodingFlags":["categorize-labels"],"result":[
            {"stream":{"app":"x","namespace":"ns"},"values":[
            ["1795743140000000001","line-a",{"structuredMetadata":{"pod":"pod-a"},"parsed":{"level":"info"}}],
            ["1795743140000000002","line-b"]]}]}}"""
        const val TWO_STREAMS =
            """{"status":"success","data":{"result":[
            {"stream":{"s":"1"},"values":[["20","s1-20",null],["10","s1-10",{}]]},
            {"stream":{"s":"2"},"values":[["30","s2-30"],["20","s2-20"]]}]}}"""
    }
}
