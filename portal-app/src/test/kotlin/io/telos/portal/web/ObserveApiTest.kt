package io.telos.portal.web

import io.kotest.matchers.shouldBe
import io.telos.portal.TestPostgres
import io.telos.portal.observe.application.port.inbound.comparison.ComparisonQuery
import io.telos.portal.observe.application.port.inbound.comparison.ComparisonResult
import io.telos.portal.observe.application.port.inbound.comparison.DeliveryComparisonInPort
import io.telos.portal.observe.application.port.inbound.comparison.SignalChange
import io.telos.portal.observe.application.port.inbound.logs.LogLine
import io.telos.portal.observe.application.port.inbound.logs.LogPage
import io.telos.portal.observe.application.port.inbound.logs.LogSearchQuery
import io.telos.portal.observe.application.port.inbound.logs.ObserveLogsInPort
import io.telos.portal.observe.application.port.inbound.metrics.MetricQuery
import io.telos.portal.observe.application.port.inbound.metrics.ObserveMetricsInPort
import io.telos.portal.observe.application.port.inbound.metrics.PanelAvailability
import io.telos.portal.observe.application.port.inbound.metrics.PanelResult
import io.telos.portal.observe.application.port.inbound.metrics.SeriesResult
import io.telos.portal.observe.application.port.inbound.traces.ObserveTracesInPort
import io.telos.portal.observe.application.port.inbound.traces.TraceDetail
import io.telos.portal.observe.application.port.inbound.traces.TraceListQuery
import io.telos.portal.observe.application.port.inbound.traces.TraceSummary
import io.telos.portal.observe.domain.model.ObserveScope
import io.telos.portal.observe.domain.model.Panel
import io.telos.portal.observe.domain.model.TraceId
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import org.springframework.http.MediaType
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.oidcLogin
import org.springframework.test.context.ActiveProfiles
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.post
import org.springframework.test.web.servlet.request.RequestPostProcessor
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper
import java.time.Duration
import java.time.Instant

/**
 * 앱 상세 > 관측 API (계획 portal-observe-mgmt-delivery observe API 설계): 인가(viewer 는 지표만, D7), 다른 팀 404, 입력 검사,
 * 응답 모양, 알림 목록(실제 DB). 관측 백엔드 조회 포트는 시험 컨텍스트에서 가짜로 둔다(백엔드 주소 설정이 없다)
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestPostgres::class, ObserveApiTest.FakePorts::class)
class ObserveApiTest {
    @Autowired
    lateinit var mvc: MockMvc

    @Autowired
    lateinit var recorded: Recorded

    private val seen get() = recorded.queries

    /** 가짜 포트가 받은 질의 (List 빈은 Spring 이 같은 타입 빈 모음으로 주입해 쓰지 않는다) */
    class Recorded {
        val queries = mutableListOf<Any>()
    }

    @Autowired
    lateinit var jdbc: JdbcClient

    private val json = JsonMapper()

    @TestConfiguration(proxyBeanMethods = false)
    class FakePorts {
        @Bean
        fun recorded() = Recorded()

        @Bean
        fun fakeMetrics(rec: Recorded): ObserveMetricsInPort =
            object : ObserveMetricsInPort {
                override fun panels(scope: ObserveScope) =
                    Panel.entries.map { PanelAvailability(it, it == Panel.CPU, if (it == Panel.CPU) null else "APP_METRICS_ABSENT") }

                override fun metric(query: MetricQuery): PanelResult {
                    rec.queries += query
                    return PanelResult(Panel.CPU, query.range.stepSeconds, listOf(SeriesResult("pod-1", listOf(1L to 0.5, 2L to null))))
                }
            }

        @Bean
        fun fakeLogs(rec: Recorded): ObserveLogsInPort =
            object : ObserveLogsInPort {
                override fun search(query: LogSearchQuery): LogPage {
                    rec.queries += query
                    val line =
                        LogLine(1_795_743_140_095_151_907L, "pod-1", "app", "info", "4bf92f3577b34da6a3ce929d0e0e4736", "hello", false)
                    return LogPage(listOf(line), if (query.beforeNanos == null) 1_795_743_140_095_151_907L else null)
                }
            }

        @Bean
        fun fakeTraces(rec: Recorded): ObserveTracesInPort =
            object : ObserveTracesInPort {
                override fun list(query: TraceListQuery): List<TraceSummary> {
                    rec.queries += query
                    return listOf(TraceSummary("4bf92f3577b34da6a3ce929d0e0e4736", "http get /api", 1_795_743_140_000_000_000L, 12))
                }

                override fun detail(
                    scope: ObserveScope,
                    id: TraceId,
                ) = TraceDetail(id.value, emptyList(), 2)
            }

        @Bean
        fun fakeComparison(rec: Recorded): DeliveryComparisonInPort =
            object : DeliveryComparisonInPort {
                override fun compare(query: ComparisonQuery): ComparisonResult {
                    rec.queries += query
                    return ComparisonResult(
                        Instant.parse("2026-11-27T01:00:00Z"),
                        query.window,
                        true,
                        listOf(SignalChange("error-rate", "ratio", 0.01, 0.2)),
                        emptyList(),
                    )
                }
            }
    }

    @BeforeEach
    fun clear() {
        seen.clear()
        jdbc.sql("delete from observe_alert").update()
    }

    private fun login(
        name: String,
        vararg groups: String,
    ) = oidcLogin().idToken { it.subject("sub-$name").claim("preferred_username", name).claim("groups", groups.toList()) }

    private val viewer = login("viewer", "tenant-team-a")
    private val dev = login("dev", "tenant-team-a")
    private val operator = login("op", "telos-operators")

    private fun get(
        path: String,
        user: RequestPostProcessor = dev,
    ): Pair<Int, JsonNode?> {
        val res =
            mvc
                .get(BASE + path) { with(user) }
                .andReturn()
                .response
        return res.status to res.contentAsString.takeIf { it.isNotBlank() }?.let { json.readTree(it) }
    }

    @Test
    fun `viewer 는 지표·알림만 본다, 로그·트레이스는 403 (D7)`() {
        get("/panels", viewer).first shouldBe 200
        get("/alerts", viewer).first shouldBe 200
        val (status, body) = get("/logs", viewer)
        status shouldBe 403
        body!!.get("code").asString() shouldBe "ACCESS_DENIED"
        get("/traces", viewer).first shouldBe 403
    }

    @Test
    fun `다른 팀 앱은 404, 대응표에 없는 환경은 404 ENVIRONMENT_NOT_FOUND`() {
        val other = mvc.get("/api/teams/team-b/apps/web/environments/alpha/observe/panels") { with(dev) }.andReturn().response
        other.status shouldBe 404
        json.readTree(other.contentAsString).get("code").asString() shouldBe "NOT_FOUND"
        val env = mvc.get("/api/teams/team-a/apps/web/environments/zeta-kr9/observe/panels") { with(dev) }.andReturn().response
        env.status shouldBe 404
        json.readTree(env.contentAsString).get("code").asString() shouldBe "ENVIRONMENT_NOT_FOUND"
    }

    @Test
    fun `패널 목록과 패널 계열 모양, step 은 서버가 정한다`() {
        val (_, panels) = get("/panels")
        panels!!.get("items").size() shouldBe Panel.entries.size
        val cpu = panels.get("items").first { it.get("id").asString() == "cpu" }
        cpu.get("available").asBoolean() shouldBe true
        panels
            .get("items")
            .first { it.get("id").asString() == "requests" }
            .get("reason")
            .asString() shouldBe "APP_METRICS_ABSENT"

        val (status, metric) = get("/metrics/cpu?from=2026-11-27T00:00:00Z&to=2026-11-27T01:00:00Z")
        status shouldBe 200
        metric!!.get("series")[0].get("points")[1][1].isNull shouldBe true
        val query = seen.single() as MetricQuery
        query.scope.namespace shouldBe "app-team-a-web"
        query.range.stepSeconds shouldBe 15
    }

    @Test
    fun `기간 역전·7일 초과·30일 밖은 400 INVALID_TIME_RANGE`() {
        val now = Instant.now()
        val cases =
            listOf(
                "from=${now.minusSeconds(60)}&to=${now.minusSeconds(120)}",
                "from=${now.minus(Duration.ofDays(8))}&to=$now",
                "from=${now.minus(Duration.ofDays(31))}&to=${now.minus(Duration.ofDays(30))}",
            )
        for (c in cases) {
            val (status, body) = get("/metrics/cpu?$c")
            status shouldBe 400
            body!!.get("code").asString() shouldBe "INVALID_TIME_RANGE"
        }
    }

    @Test
    fun `로그는 커서로 이어지고 수준·traceId·limit 형식을 검사한다`() {
        val res =
            mvc
                .get("$BASE/logs") {
                    with(dev)
                    param("level", "INFO")
                    param("q", "\"boom\"")
                    param("pod", "pod-1")
                }.andReturn()
                .response
        res.status shouldBe 200
        val page = json.readTree(res.contentAsString)
        page.get("items")[0].get("traceId").asString() shouldBe "4bf92f3577b34da6a3ce929d0e0e4736"
        page.get("items")[0].get("time").asString() shouldBe "2026-11-27T01:32:20.095151907Z"
        val cursor = page.get("nextCursor").asString()
        val first = seen.single() as LogSearchQuery
        first.filter.logql(first.scope) shouldBe
            "{cluster=\"alpha\",namespace=\"app-team-a-web\"} | pod=\"pod-1\" | detected_level=\"info\" |= \"\\\"boom\\\"\""

        val (_, next) = get("/logs?cursor=$cursor")
        next!!.get("nextCursor").isNull shouldBe true
        (seen.last() as LogSearchQuery).beforeNanos shouldBe 1_795_743_140_095_151_907L

        get("/logs?level=verbose").first shouldBe 400
        get("/logs?level=verbose").second!!.get("code").asString() shouldBe "INVALID_FILTER"
        get("/logs?traceId=XYZ").second!!.get("code").asString() shouldBe "INVALID_FILTER"
        get("/logs?limit=501").second!!.get("code").asString() shouldBe "INVALID_PAGE_REQUEST"
        get("/logs?cursor=@@").second!!.get("code").asString() shouldBe "INVALID_PAGE_REQUEST"
    }

    @Test
    fun `트레이스 목록과 상세, 잘못된 traceId 는 400`() {
        val (status, list) = get("/traces?minDurationMs=100&errorsOnly=true")
        status shouldBe 200
        list!!.get("items")[0].get("durationMs").asLong() shouldBe 12
        (seen.single() as TraceListQuery).errorsOnly shouldBe true
        get("/traces/4bf92f3577b34da6a3ce929d0e0e4736").second!!.get("hiddenSpans").asInt() shouldBe 2
        get("/traces/not-a-trace").second!!.get("code").asString() shouldBe "INVALID_FILTER"
    }

    @Test
    fun `배포 전후 비교는 window 를 검사하고 deploy Read 도 본다`() {
        val sha = "a".repeat(40)
        val (status, body) = get("/deliveries/$sha/comparison?window=10m")
        status shouldBe 200
        body!!.get("windowMinutes").asLong() shouldBe 10
        body.get("signals")[0].get("after").asDouble() shouldBe 0.2
        get("/deliveries/$sha/comparison?window=2h").second!!.get("code").asString() shouldBe "INVALID_FILTER"
        get("/deliveries/not-a-sha/comparison").second!!.get("code").asString() shouldBe "INVALID_IDENTIFIER"
    }

    @Test
    fun `앱 알림은 그 앱 네임스페이스만, 플랫폼 알림은 운영자만`() {
        fun alert(
            fp: String,
            ns: String,
        ) = mapOf(
            "status" to "firing",
            "labels" to mapOf("alertname" to "X-$fp", "cluster" to "alpha", "namespace" to ns),
            "startsAt" to "2026-11-27T01:00:00Z",
            "fingerprint" to fp,
        )
        val body =
            json.writeValueAsString(
                mapOf(
                    "alerts" to
                        listOf(
                            alert("0000000000000001", "app-team-a-web"),
                            alert("0000000000000002", "app-team-a-api"),
                            alert("0000000000000003", "telos-observability"),
                        ),
                ),
            )
        mvc
            .post("/hooks/observe/alertmanager") {
                contentType = MediaType.APPLICATION_JSON
                content = body
                header("Authorization", "Bearer test-alerting-token")
            }.andReturn()
            .response.status shouldBe 204

        val (appStatus, app) = get("/alerts?state=FIRING")
        appStatus shouldBe 200
        app!!.get("items").values().map { it.get("fingerprint").asString() } shouldBe listOf("0000000000000001")
        get("/alerts?state=open").second!!.get("code").asString() shouldBe "INVALID_FILTER"

        val platform = mvc.get("/api/platform/alerts") { with(operator) }.andReturn().response
        platform.status shouldBe 200
        json.readTree(platform.contentAsString).get("items").size() shouldBe 1
        mvc
            .get("/api/platform/alerts") { with(dev) }
            .andReturn()
            .response.status shouldBe 403
    }

    private companion object {
        const val BASE = "/api/teams/team-a/apps/web/environments/alpha/observe"
    }
}
