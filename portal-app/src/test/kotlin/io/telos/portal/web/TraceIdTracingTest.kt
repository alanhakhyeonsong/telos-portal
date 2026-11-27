package io.telos.portal.web

import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.kotest.matchers.string.shouldMatch
import io.micrometer.tracing.Tracer
import io.opentelemetry.sdk.common.CompletableResultCode
import io.opentelemetry.sdk.trace.SdkTracerProvider
import io.opentelemetry.sdk.trace.data.SpanData
import io.opentelemetry.sdk.trace.export.SpanExporter
import io.telos.portal.TestPostgres
import io.telos.portal.common.web.TraceIds
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.micrometer.tracing.test.autoconfigure.AutoConfigureTracing
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Import
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.oidcLogin
import org.springframework.test.context.ActiveProfiles
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.get
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RestController
import tools.jackson.databind.json.JsonMapper
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit

/**
 * 요청 추적 ID 와 OpenTelemetry (ADR 0023 2026-11-27 갱신, 계획 portal-observe-mgmt-delivery B1).
 * 응답 헤더 X-Trace-Id, 로그 MDC traceId, 현재 서버 스팬의 트레이스 ID 가 같은 값이고, 들어오는 traceparent 는 그 값을 정하지 못한다.
 * 배포(portal-deploy)와 같게 추적 내보내기를 켠다. 내보내기가 꺼지면 Boot 가 전파기를 no-op 으로 두어 traceparent 를 원래 읽지 않으므로
 * 이 시험이 PropagationHeaderFilter 를 확인하지 못한다. OTLP 내보내기만 꺼서 시험이 수집기에 닿지 않게 한다
 */
@SpringBootTest(properties = ["management.tracing.export.enabled=true", "management.tracing.export.otlp.enabled=false"])
@AutoConfigureTracing
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestPostgres::class, TraceIdTracingTest.Probe::class, TraceIdTracingTest.Spans::class)
class TraceIdTracingTest {
    @Autowired
    lateinit var mvc: MockMvc

    @Autowired
    lateinit var exported: Spans

    @Autowired
    lateinit var tracerProvider: SdkTracerProvider

    private val json = JsonMapper()

    /** 내보낸 스팬을 모은다 (OTLP 대신). 이 설정 클래스 자신이 SpanExporter 빈이다 */
    @TestConfiguration(proxyBeanMethods = false)
    class Spans : SpanExporter {
        val items = CopyOnWriteArrayList<SpanData>()

        override fun export(spans: Collection<SpanData>): CompletableResultCode {
            items += spans
            return CompletableResultCode.ofSuccess()
        }

        override fun flush(): CompletableResultCode = CompletableResultCode.ofSuccess()

        override fun shutdown(): CompletableResultCode = CompletableResultCode.ofSuccess()
    }

    private val dev =
        oidcLogin().idToken { it.subject("sub-dev").claim("preferred_username", "dev").claim("groups", listOf("tenant-team-a")) }

    /** 요청 처리 중 보이는 값을 그대로 돌려주는 시험 전용 API */
    @TestConfiguration(proxyBeanMethods = false)
    @RestController
    class Probe(
        private val tracer: Tracer,
    ) {
        @GetMapping("/api/test/trace")
        fun trace(): Map<String, String?> =
            mapOf(
                "span" to tracer.currentSpan()?.context()?.traceId(),
                "parent" to tracer.currentSpan()?.context()?.parentId(),
                "mdc" to TraceIds.current(),
            )
    }

    @Test
    fun `X-Trace-Id 는 서버 스팬 트레이스 ID 이고 MDC 와 같다`() {
        val res = mvc.get("/api/test/trace") { with(dev) }.andReturn().response
        res.status shouldBe 200
        val body = json.readTree(res.contentAsString)
        val header = res.getHeader(TraceIds.HEADER)!!
        header shouldMatch Regex("^[0-9a-f]{32}$")
        body.get("span").asString() shouldBe header
        body.get("mdc").asString() shouldBe header
    }

    @Test
    fun `들어오는 traceparent 는 받지 않는다`() {
        val res =
            mvc
                .get("/api/test/trace") {
                    with(dev)
                    header("traceparent", "00-$INCOMING-$INCOMING_SPAN-01")
                    header("b3", "$INCOMING-$INCOMING_SPAN-1")
                }.andReturn()
                .response
        val body = json.readTree(res.contentAsString)
        res.getHeader(TraceIds.HEADER) shouldNotBe INCOMING
        body.get("span").asString() shouldNotBe INCOMING
        // 들어온 스팬을 부모로 잇지 않는다 (보안 필터 관측 스팬이 사이에 있을 수 있어 부모가 비었는지는 보지 않는다)
        body.get("parent")?.asString() shouldNotBe INCOMING_SPAN
    }

    @Test
    fun `보안 필터 오류 응답도 같은 규칙이다`() {
        val res = mvc.get("/api/me") { header("traceparent", "00-$INCOMING-$INCOMING_SPAN-01") }.andReturn().response
        res.status shouldBe 401
        val traceId = json.readTree(res.contentAsString).get("traceId").asString()
        traceId shouldMatch Regex("^[0-9a-f]{32}$")
        traceId shouldNotBe INCOMING
        res.getHeader(TraceIds.HEADER) shouldBe traceId
    }

    @Test
    fun `프로브 요청은 어떤 스팬도 남기지 않는다 (보안 필터 관측 포함)`() {
        tracerProvider.forceFlush().join(5, TimeUnit.SECONDS)
        exported.items.clear()
        mvc
            .get("/healthz")
            .andReturn()
            .response.status shouldBe 200
        val traced =
            mvc
                .get("/api/me")
                .andReturn()
                .response
                .getHeader(TraceIds.HEADER)!!
        tracerProvider.forceFlush().join(5, TimeUnit.SECONDS)
        // 요청 처리 스팬(http·보안 필터)만 본다. 스케줄 작업(배포 기록 주기 조회 등) 트레이스가 같은 시간에 섞일 수 있다(CI 에서 실패)
        val requestTraces =
            exported.items
                .filter { it.name.startsWith("http") || it.name.startsWith("security") || it.name.startsWith("authorize") }
                .map { it.traceId }
                .toSet()
        requestTraces shouldBe setOf(traced)
    }

    private companion object {
        const val INCOMING = "4bf92f3577b34da6a3ce929d0e0e4736"
        const val INCOMING_SPAN = "00f067aa0ba902b7"
    }
}
