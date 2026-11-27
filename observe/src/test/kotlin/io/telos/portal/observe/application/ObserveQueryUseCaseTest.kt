package io.telos.portal.observe.application

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.telos.portal.observe.application.port.inbound.comparison.ComparisonQuery
import io.telos.portal.observe.application.port.inbound.logs.LogSearchQuery
import io.telos.portal.observe.application.port.inbound.traces.TraceListQuery
import io.telos.portal.observe.application.port.outbound.alert.AlertStoreOutPort
import io.telos.portal.observe.application.port.outbound.delivery.DeliveryTime
import io.telos.portal.observe.application.port.outbound.delivery.DeliveryTimeOutPort
import io.telos.portal.observe.application.port.outbound.logs.LogRecord
import io.telos.portal.observe.application.port.outbound.logs.LogsOutPort
import io.telos.portal.observe.application.port.outbound.metrics.MetricSample
import io.telos.portal.observe.application.port.outbound.metrics.MetricsOutPort
import io.telos.portal.observe.application.port.outbound.traces.SpanRecord
import io.telos.portal.observe.application.port.outbound.traces.TracesOutPort
import io.telos.portal.observe.application.service.DeliveryComparisonUseCase
import io.telos.portal.observe.application.service.ObserveLogsUseCase
import io.telos.portal.observe.application.service.ObserveMetricsUseCase
import io.telos.portal.observe.application.service.ObserveTracesUseCase
import io.telos.portal.observe.domain.exception.DeliveryNotFoundException
import io.telos.portal.observe.domain.exception.NotDeployedException
import io.telos.portal.observe.domain.exception.TraceNotFoundException
import io.telos.portal.observe.domain.model.AppName
import io.telos.portal.observe.domain.model.CommitSha
import io.telos.portal.observe.domain.model.EnvironmentId
import io.telos.portal.observe.domain.model.LogFilter
import io.telos.portal.observe.domain.model.ObserveScope
import io.telos.portal.observe.domain.model.PanelKind
import io.telos.portal.observe.domain.model.TenantId
import io.telos.portal.observe.domain.model.TimeRange
import io.telos.portal.observe.domain.model.TraceId
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset

class ObserveQueryUseCaseTest :
    BehaviorSpec({
        val now = Instant.parse("2026-11-27T02:00:00Z")
        val clock = Clock.fixed(now, ZoneOffset.UTC)
        val scope = ObserveScope(TenantId("team-a"), AppName("web"), EnvironmentId("alpha-kr1"))
        val traceId = TraceId("4bf92f3577b34da6a3ce929d0e0e4736")

        fun span(
            id: String,
            cluster: String,
            namespace: String,
            attrs: Map<String, String> = emptyMap(),
        ) = SpanRecord(
            id,
            null,
            "span-$id",
            1,
            2,
            false,
            mapOf("cluster" to cluster, "namespace" to namespace, "service.name" to "web"),
            attrs,
        )

        Given("앱 지표가 없는 앱") {
            val metrics = mockk<MetricsOutPort>()
            every { metrics.instant(any(), now) } returns emptyList()
            When("패널 목록을 보면") {
                val panels = ObserveMetricsUseCase(metrics, clock).panels(scope)
                Then("리소스 패널만 쓸 수 있고 앱 패널은 APP_METRICS_ABSENT") {
                    panels.filter { it.available }.all { it.panel.kind == PanelKind.RESOURCE } shouldBe true
                    panels.first { it.panel.kind == PanelKind.APP }.reason shouldBe "APP_METRICS_ABSENT"
                }
            }
        }

        Given("다른 팀·도구 스팬이 섞인 트레이스") {
            val traces = mockk<TracesOutPort>()
            every { traces.trace(traceId) } returns
                listOf(
                    span("a", "alpha-kr1", "app-team-a-web", mapOf("uri" to "/api", "http.url" to "http://x/?token=s")),
                    span("b", "alpha-kr1", "app-team-b-api"),
                    span("c", "mgmt-kr1", "app-team-a-web"),
                )
            val useCase = ObserveTracesUseCase(traces)
            When("상세를 보면") {
                val detail = useCase.detail(scope, traceId)
                Then("범위 안 스팬만 보이고 나머지는 개수만, 속성은 허용 목록만") {
                    detail.spans.map { it.spanId } shouldBe listOf("a")
                    detail.hiddenSpans shouldBe 2
                    detail.spans.single().attributes shouldBe mapOf("uri" to "/api")
                }
            }
            When("범위 안 스팬이 없는 앱으로 보면") {
                val other = ObserveScope(TenantId("team-c"), AppName("web"), EnvironmentId("alpha-kr1"))
                Then("TRACE_NOT_FOUND") { shouldThrow<TraceNotFoundException> { useCase.detail(other, traceId) } }
            }
        }

        Given("트레이스 목록 조건") {
            val traces = mockk<TracesOutPort>()
            val q = slot<String>()
            every { traces.search(capture(q), any(), 20) } returns emptyList()
            When("최소 지연·오류만으로 찾으면") {
                ObserveTracesUseCase(traces).list(TraceListQuery(scope, TimeRange.of(null, null, now), 250, true, 20))
                Then("TraceQL 에 범위 라벨과 조건이 들어간다") {
                    q.captured shouldBe
                        "{resource.cluster=\"alpha-kr1\" && resource.namespace=\"app-team-a-web\" && duration >= 250ms && status = error}"
                }
            }
        }

        Given("로그가 limit 보다 많다") {
            val logs = mockk<LogsOutPort>()
            val end = slot<Long>()
            val base = (now.epochSecond - 60) * 1_000_000_000L
            every { logs.query(any(), any(), capture(end), 3) } answers {
                listOf(30L, 20L, 10L).map {
                    LogRecord(
                        base + it,
                        "m".repeat(
                            if (it ==
                                30L
                            ) {
                                9000
                            } else {
                                3
                            },
                        ),
                        mapOf("pod" to "p", "trace_id" to "t"),
                    )
                }
            }
            val useCase = ObserveLogsUseCase(logs)
            When("2줄씩 보면") {
                val page =
                    useCase.search(
                        LogSearchQuery(scope, TimeRange.of(null, null, now), LogFilter.of(null, null, null, null), 2, base + 40L),
                    )
                Then("2줄과 다음 커서(마지막 줄 시각), 긴 줄은 8 KiB 에서 자른다") {
                    page.lines.map { it.timestampNanos - base } shouldBe listOf(30L, 20L)
                    page.nextBeforeNanos shouldBe base + 20L
                    page.lines.first().truncated shouldBe true
                    page.lines
                        .first()
                        .message.length shouldBe 8192
                    end.captured shouldBe base + 40L
                }
            }
        }

        Given("배포 전후 비교") {
            val deliveries = mockk<DeliveryTimeOutPort>()
            val metrics = mockk<MetricsOutPort>()
            val alerts = mockk<AlertStoreOutPort>()
            val sha = CommitSha("a".repeat(40))
            every { alerts.list(any()) } returns emptyList()
            val useCase = DeliveryComparisonUseCase(deliveries, metrics, alerts, clock)

            When("배포 기록이 없으면") {
                every { deliveries.find(scope, sha) } returns null
                Then("DELIVERY_NOT_FOUND") {
                    shouldThrow<DeliveryNotFoundException> { useCase.compare(ComparisonQuery(scope, sha, Duration.ofMinutes(30))) }
                }
            }
            When("배포 시각이 없으면") {
                every { deliveries.find(scope, sha) } returns DeliveryTime(null)
                Then("NOT_DEPLOYED") {
                    shouldThrow<NotDeployedException> { useCase.compare(ComparisonQuery(scope, sha, Duration.ofMinutes(30))) }
                }
            }
            When("배포 뒤 10분만 지났으면") {
                val deployedAt = now.minus(Duration.ofMinutes(10))
                every { deliveries.find(scope, sha) } returns DeliveryTime(deployedAt)
                val queries = mutableListOf<Pair<String, Instant>>()
                every { metrics.instant(any(), any()) } answers {
                    queries += firstArg<String>() to secondArg<Instant>()
                    listOf(MetricSample(emptyMap(), 1.0))
                }
                val result = useCase.compare(ComparisonQuery(scope, sha, Duration.ofMinutes(30)))
                Then("앞은 30분, 뒤는 지금까지 10분을 보고 afterComplete=false") {
                    result.afterComplete shouldBe false
                    queries.first { it.second == deployedAt }.first shouldContain "[1800s]"
                    queries.first { it.second == now }.first shouldContain "[600s]"
                    result.signals.map { it.id } shouldBe listOf("requests", "error-rate", "latency-p95", "restarts", "cpu", "memory")
                }
            }
            When("배포 직후(1분 미만)면") {
                every { deliveries.find(scope, sha) } returns DeliveryTime(now.minusSeconds(30))
                every { metrics.instant(any(), any()) } returns listOf(MetricSample(emptyMap(), 2.0))
                val result = useCase.compare(ComparisonQuery(scope, sha, Duration.ofMinutes(10)))
                Then("뒤 값은 비운다") { result.signals.all { it.after == null && it.before == 2.0 } shouldBe true }
            }
        }
    })
