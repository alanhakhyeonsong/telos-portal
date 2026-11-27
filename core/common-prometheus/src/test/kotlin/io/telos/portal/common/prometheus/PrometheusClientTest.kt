package io.telos.portal.common.prometheus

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

/** Prometheus HTTP API 계약 (2026-11-27 실측 응답 모양) */
class PrometheusClientTest {
    private val server = WireMockServer(options().dynamicPort())
    private lateinit var client: PrometheusClient

    @BeforeEach
    fun start() {
        server.start()
        client = PrometheusClient(server.baseUrl())
    }

    @AfterEach
    fun stop() = server.stop()

    @Test
    fun `범위 질의는 epoch 초와 step 을 보내고 시계열을 파싱하며 NaN 과 Inf 는 null 이다`() {
        server.stubFor(
            get(urlPathEqualTo("/api/v1/query_range"))
                .withQueryParam("query", equalTo("up{pod=\"a b\"}"))
                .withQueryParam("start", equalTo("1795743354"))
                .withQueryParam("end", equalTo("1795744254"))
                .withQueryParam("step", equalTo("300"))
                .willReturn(aResponse().withBody(RANGE)),
        )
        val series = client.queryRange("up{pod=\"a b\"}", Instant.ofEpochSecond(1795743354), Instant.ofEpochSecond(1795744254), 300)
        series.size shouldBe 2
        series[0].labels shouldBe mapOf("pod" to "pod-a")
        series[0].points shouldBe listOf(PromPoint(1795743354, 0.5))
        series[1].points shouldBe
            listOf(PromPoint(1795743354, 0.25), PromPoint(1795743654, null), PromPoint(1795743954, null), PromPoint(1795744254, null))
    }

    @Test
    fun `결과가 비어 있으면 빈 목록이다`() {
        server.stubFor(get(urlPathEqualTo("/api/v1/query_range")).willReturn(aResponse().withBody(EMPTY)))
        client.queryRange("up", Instant.EPOCH, Instant.ofEpochSecond(60), 15) shouldBe emptyList()
    }

    @Test
    fun `즉시 질의는 time 을 epoch 초로 보내고 소수점 시각 표본을 파싱한다`() {
        server.stubFor(
            get(urlPathEqualTo("/api/v1/query"))
                .withQueryParam("query", equalTo("sum(up)"))
                .withQueryParam("time", equalTo("1795744255"))
                .willReturn(aResponse().withBody(VECTOR)),
        )
        val samples = client.query("sum(up)", Instant.ofEpochSecond(1795744255))
        samples shouldBe listOf(PromSample(emptyMap(), 0.25), PromSample(mapOf("job" to "x"), null))
    }

    @Test
    fun `표본 값이 없으면 null 이다`() {
        server.stubFor(
            get(urlPathEqualTo("/api/v1/query"))
                .willReturn(aResponse().withBody("""{"status":"success","data":{"resultType":"vector","result":[{"metric":{}}]}}""")),
        )
        client
            .query("up", Instant.EPOCH)
            .single()
            .value
            .shouldBeNull()
    }

    @Test
    fun `잘못된 질의의 400 은 ToolApiException 이고 메시지에 오류 본문이 없다`() {
        server.stubFor(get(urlPathEqualTo("/api/v1/query_range")).willReturn(aResponse().withStatus(400).withBody(ERROR)))
        val e = shouldThrow<ToolApiException> { client.queryRange("up{", Instant.EPOCH, Instant.ofEpochSecond(60), 15) }
        e.status shouldBe 400
        e.path shouldBe "/api/v1/query_range"
        e.message!! shouldNotContain "parse error"
        e.message!! shouldNotContain "up{"
    }

    @Test
    fun `422 와 503 도 ToolApiException 이다`() {
        server.stubFor(get(urlPathEqualTo("/api/v1/query")).willReturn(aResponse().withStatus(422).withBody(ERROR)))
        shouldThrow<ToolApiException> { client.query("up", Instant.EPOCH) }.status shouldBe 422
        server.stubFor(get(urlPathEqualTo("/api/v1/query")).willReturn(aResponse().withStatus(503).withBody(ERROR)))
        shouldThrow<ToolApiException> { client.query("up", Instant.EPOCH) }.message!! shouldNotContain "parse error"
    }

    private companion object {
        const val RANGE =
            """{"status":"success","data":{"resultType":"matrix","result":[
            {"metric":{"pod":"pod-a"},"values":[[1795743354,"0.5"]]},
            {"metric":{},"values":[[1795743354,"0.25"],[1795743654,"NaN"],[1795743954,"+Inf"],[1795744254,"-Inf"]]}]}}"""
        const val EMPTY = """{"status":"success","data":{"resultType":"matrix","result":[]}}"""
        const val VECTOR =
            """{"status":"success","data":{"resultType":"vector","result":[
            {"metric":{},"value":[1795744255.051,"0.25"]},
            {"metric":{"job":"x"},"value":[1795744255.051,"NaN"]}]}}"""
        const val ERROR = """{"status":"error","errorType":"bad_data","error":"parse error: unexpected end"}"""
    }
}
