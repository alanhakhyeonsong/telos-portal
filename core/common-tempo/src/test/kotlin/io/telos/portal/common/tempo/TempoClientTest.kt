package io.telos.portal.common.tempo

import com.github.tomakehurst.wiremock.WireMockServer
import com.github.tomakehurst.wiremock.client.WireMock.aResponse
import com.github.tomakehurst.wiremock.client.WireMock.equalTo
import com.github.tomakehurst.wiremock.client.WireMock.get
import com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo
import com.github.tomakehurst.wiremock.core.WireMockConfiguration.options
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldNotContain
import io.telos.portal.common.http.ToolApiException
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.time.Instant

/** Tempo HTTP API 계약 (2026-11-27 실측 응답 모양) */
class TempoClientTest {
    private val server = WireMockServer(options().dynamicPort())
    private lateinit var client: TempoClient

    @BeforeEach
    fun start() {
        server.start()
        client = TempoClient(server.baseUrl())
    }

    @AfterEach
    fun stop() = server.stop()

    @Test
    fun `검색은 q 와 epoch 초와 limit 를 보내고 요약을 파싱한다`() {
        server.stubFor(
            get(urlPathEqualTo("/api/search"))
                .withQueryParam("q", equalTo("{ resource.service.name = \"x y\" }"))
                .withQueryParam("start", equalTo("1795743000"))
                .withQueryParam("end", equalTo("1795744000"))
                .withQueryParam("limit", equalTo("20"))
                .willReturn(aResponse().withBody(SEARCH)),
        )
        val r =
            client.search(
                "{ resource.service.name = \"x y\" }",
                Instant.ofEpochSecond(1795743000),
                Instant.ofEpochSecond(1795744000),
                20,
            )
        r.size shouldBe 3
        r[0] shouldBe TempoTraceSummary("186ef049a284f82da934dc28b610cd2e", "svc", "root-a", 1795743482499710898, null)
        r[1].durationMs shouldBe 9
        r[2].traceId shouldBe "0000000000000000000000000000abcd"
        r[2].rootServiceName.shouldBeNull()
        r[2].rootTraceName.shouldBeNull()
    }

    @Test
    fun `검색 결과가 없으면 빈 목록이다`() {
        server.stubFor(get(urlPathEqualTo("/api/search")).willReturn(aResponse().withBody("""{"traces":[],"metrics":{}}""")))
        client.search("{}", Instant.EPOCH, Instant.ofEpochSecond(60), 5) shouldBe emptyList()
    }

    @Test
    fun `트레이스는 base64 id 를 16진수로 바꾸고 속성을 문자열로 편다`() {
        server.stubFor(get(urlPathEqualTo("/api/v2/traces/$TRACE_ID")).willReturn(aResponse().withBody(TRACE)))
        val spans = client.trace(TRACE_ID)!!.spans
        spans.size shouldBe 2
        val root = spans[0]
        root.traceId shouldBe TRACE_ID
        root.spanId shouldBe "14e45fbbc885fd93"
        root.parentSpanId.shouldBeNull()
        root.name shouldBe "root-a"
        root.kind shouldBe "SPAN_KIND_SERVER"
        root.startNanos shouldBe 1795743482499710898
        root.endNanos shouldBe 1795743482500554078
        root.error shouldBe false
        root.resource shouldBe mapOf("service.name" to "svc", "pod" to "pod-a")
        root.attributes shouldBe mapOf("status" to "200", "ok" to "true", "ratio" to "0.5", "uri" to "/x")
        val child = spans[1]
        child.spanId shouldBe "0102030405060708"
        child.parentSpanId shouldBe "14e45fbbc885fd93"
        child.error shouldBe true
        child.kind.shouldBeNull()
        child.attributes shouldBe emptyMap()
    }

    @Test
    fun `404 는 null 이다`() {
        server.stubFor(get(urlPathEqualTo("/api/v2/traces/$TRACE_ID")).willReturn(aResponse().withStatus(404).withBody("not found")))
        client.trace(TRACE_ID).shouldBeNull()
    }

    @Test
    fun `형식이 틀린 traceId 는 호출 전에 거부한다`() {
        shouldThrow<IllegalArgumentException> { client.trace("ABC") }
        shouldThrow<IllegalArgumentException> { client.trace(TRACE_ID.uppercase()) }
        shouldThrow<IllegalArgumentException> { client.trace("../$TRACE_ID") }
        server.allServeEvents.size shouldBe 0
    }

    @Test
    fun `오류 상태는 ToolApiException 이고 메시지에 본문이 없다`() {
        server.stubFor(get(urlPathEqualTo("/api/search")).willReturn(aResponse().withStatus(400).withBody("invalid traceql: secret-text")))
        val e = shouldThrow<ToolApiException> { client.search("{", Instant.EPOCH, Instant.ofEpochSecond(60), 5) }
        e.status shouldBe 400
        e.message!! shouldNotContain "secret-text"
        server.stubFor(get(urlPathEqualTo("/api/v2/traces/$TRACE_ID")).willReturn(aResponse().withStatus(500).withBody("secret-text")))
        shouldThrow<ToolApiException> { client.trace(TRACE_ID) }.message!! shouldNotContain "secret-text"
    }

    private companion object {
        const val TRACE_ID = "186ef049a284f82da934dc28b610cd2e"
        const val SEARCH =
            """{"traces":[
            {"traceID":"186ef049a284f82da934dc28b610cd2e","rootServiceName":"svc","rootTraceName":"root-a","startTimeUnixNano":"1795743482499710898"},
            {"traceID":"214b8566f2484b77f70edb76088040e8","rootServiceName":"svc","rootTraceName":"root-b","startTimeUnixNano":"1795743477062389970","durationMs":9},
            {"traceID":"ABCD","startTimeUnixNano":"1795743477062389971","durationMs":0}],
            "metrics":{"inspectedBytes":"1"}}"""
        const val TRACE =
            """{"trace":{"resourceSpans":[{"resource":{"attributes":[
            {"key":"service.name","value":{"stringValue":"svc"}},{"key":"pod","value":{"stringValue":"pod-a"}}]},
            "scopeSpans":[{"scope":{"name":"s"},"spans":[
            {"traceId":"GG7wSaKE+C2pNNwothDNLg==","spanId":"FORfu8iF/ZM=","name":"root-a","kind":"SPAN_KIND_SERVER",
            "startTimeUnixNano":"1795743482499710898","endTimeUnixNano":"1795743482500554078",
            "attributes":[{"key":"status","value":{"intValue":"200"}},{"key":"ok","value":{"boolValue":true}},
            {"key":"ratio","value":{"doubleValue":0.5}},{"key":"uri","value":{"stringValue":"/x"}}],
            "status":{}},
            {"traceId":"GG7wSaKE+C2pNNwothDNLg==","spanId":"AQIDBAUGBwg=","parentSpanId":"FORfu8iF/ZM=","name":"child",
            "startTimeUnixNano":"1795743482499710900","endTimeUnixNano":"1795743482500000000",
            "status":{"code":"STATUS_CODE_ERROR","message":"m"}}]}]}]}}"""
    }
}
