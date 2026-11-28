package io.telos.portal.observe.domain

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import io.telos.portal.observe.domain.exception.InvalidFilterException
import io.telos.portal.observe.domain.exception.InvalidIdentifierException
import io.telos.portal.observe.domain.exception.InvalidTimeRangeException
import io.telos.portal.observe.domain.model.AppName
import io.telos.portal.observe.domain.model.EnvironmentId
import io.telos.portal.observe.domain.model.LogFilter
import io.telos.portal.observe.domain.model.ObserveScope
import io.telos.portal.observe.domain.model.Panel
import io.telos.portal.observe.domain.model.TenantId
import io.telos.portal.observe.domain.model.TimeRange
import io.telos.portal.observe.domain.model.TraceId
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant

/** 관측 조회 규칙 (계획 portal-observe-mgmt-delivery C-3·C-4·C-7): 기간, step, 범위 라벨, LogQL 이스케이프 */
class ObserveQueryModelTest {
    private val now = Instant.parse("2026-11-27T02:00:07Z")
    private val scope = ObserveScope(TenantId("team-a"), AppName("web"), EnvironmentId("alpha-kr1"))

    @Test
    fun `기본 기간은 최근 1시간이고 끝은 step 경계로 내린다`() {
        val r = TimeRange.of(null, null, now)
        r.stepSeconds shouldBe 15
        r.to shouldBe Instant.parse("2026-11-27T02:00:00Z")
        r.from shouldBe Instant.parse("2026-11-27T01:00:00Z")
        r.rateWindowSeconds shouldBe 60
        // 로그·트레이스는 내리지 않은 기간이다 (최근 줄이 빠지지 않게)
        r.requestedTo shouldBe now
        r.requestedFrom shouldBe now.minus(Duration.ofHours(1))
        // 같은 15초 안의 반복 조회는 같은 지표 질의 기간이다 (결과 캐시)
        TimeRange.of(null, null, now.plusSeconds(5)).let { (it.from to it.to) shouldBe (r.from to r.to) }
    }

    @Test
    fun `step 은 300점 이하가 되게 늘어난다 (7일이면 2016초)`() {
        val r = TimeRange.of(now.minus(Duration.ofDays(7)), now, now)
        r.stepSeconds shouldBe 2016
        r.rateWindowSeconds shouldBe 2016
        (r.duration.seconds / r.stepSeconds <= TimeRange.MAX_POINTS) shouldBe true
    }

    @Test
    fun `기간 경계값`() {
        TimeRange.of(now.minus(Duration.ofDays(7)), now, now)
        shouldThrow<InvalidTimeRangeException> { TimeRange.of(now.minus(Duration.ofDays(7)).minusSeconds(1), now, now) }
        shouldThrow<InvalidTimeRangeException> { TimeRange.of(now, now, now) }
        shouldThrow<InvalidTimeRangeException> {
            TimeRange.of(
                now.minus(Duration.ofDays(30)).minusSeconds(1),
                now.minus(Duration.ofDays(29)),
                now,
            )
        }
        shouldThrow<InvalidTimeRangeException> { TimeRange.of(now, now.plus(Duration.ofMinutes(6)), now) }
        // 시작이 미래면 끝을 지금으로 자른 뒤 역전이 되므로 거부한다
        shouldThrow<InvalidTimeRangeException> { TimeRange.of(now.plusSeconds(60), now.plusSeconds(240), now) }
        // 시계가 조금 어긋난 미래 끝값은 지금으로 자른다
        TimeRange.of(now.minusSeconds(600), now.plusSeconds(120), now).to.isAfter(now) shouldBe false
    }

    @Test
    fun `범위 라벨은 서버가 붙이고 앱 지표는 프로브를 뺀다`() {
        val q =
            Panel.REQUESTS
                .queries(scope, 60)
                .single()
                .promql
        q shouldContain "cluster=\"alpha-kr1\",namespace=\"app-team-a-web\""
        q shouldContain "uri!~\"/healthz|/readyz\""
        Panel.LATENCY.queries(scope, 60).map { it.name } shouldBe listOf("p95", "avg")
        Panel.byId("nope") shouldBe null
    }

    @Test
    fun `LogQL 은 값을 이스케이프한 문자열로만 넣는다`() {
        val f = LogFilter.of("pod-1", "ERROR", "a\"} |= \"x\\", "4bf92f3577b34da6a3ce929d0e0e4736")
        f.logql(scope) shouldBe
            "{cluster=\"alpha-kr1\",namespace=\"app-team-a-web\"} | pod=\"pod-1\" | trace_id=\"4bf92f3577b34da6a3ce929d0e0e4736\"" +
            " | detected_level=\"error\" |= \"a\\\"} |= \\\"x\\\\\""
        LogFilter.of(null, null, null, null).logql(scope) shouldNotContain "|"
    }

    @Test
    fun `로그 조건 검사`() {
        shouldThrow<InvalidFilterException> { LogFilter.of(null, "verbose", null, null) }
        shouldThrow<InvalidFilterException> { LogFilter.of(null, null, "x".repeat(LogFilter.KEYWORD_MAX + 1), null) }
        LogFilter.of(null, null, "x".repeat(LogFilter.KEYWORD_MAX), null)
        shouldThrow<InvalidFilterException> { LogFilter.of(null, null, "a\nb", null) }
        shouldThrow<InvalidIdentifierException> { LogFilter.of("Pod_1", null, null, null) }
        shouldThrow<InvalidFilterException> { TraceId("0".repeat(32)) }
        shouldThrow<InvalidFilterException> { TraceId("4BF92F3577B34DA6A3CE929D0E0E4736") }
    }

    @Test
    fun `팀 ID 는 42자까지 허용하고 43자는 거부한다 (ADR 0032)`() {
        TenantId("a".repeat(42)).value.length shouldBe 42
        shouldThrow<InvalidIdentifierException> { TenantId("a".repeat(43)) }
        AppName("a".repeat(63)).value.length shouldBe 63
    }
}
