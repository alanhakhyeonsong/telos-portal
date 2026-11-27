package io.telos.portal.web

import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.kotest.matchers.string.shouldMatch
import io.micrometer.tracing.Span
import io.micrometer.tracing.TraceContext
import io.micrometer.tracing.Tracer
import io.mockk.every
import io.mockk.mockk
import io.telos.portal.common.web.TraceIds
import jakarta.servlet.DispatcherType
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.slf4j.MDC
import org.springframework.beans.factory.ObjectProvider
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.mock.web.MockHttpServletResponse

/** TraceIdFilter 의 값 출처 (ADR 0023 2026-11-27 갱신): 현재 스팬, 없으면 새 값, 오류 디스패치는 첫 값 */
class TraceIdFilterTest {
    @AfterEach
    fun clear() = MDC.clear()

    private fun provider(tracer: Tracer?): ObjectProvider<Tracer> = mockk { every { getIfAvailable() } returns tracer }

    private fun tracerWith(traceId: String): Tracer {
        val context = mockk<TraceContext> { every { traceId() } returns traceId }
        val span = mockk<Span> { every { context() } returns context }
        return mockk { every { currentSpan() } returns span }
    }

    @Test
    fun `현재 스팬이 있으면 그 트레이스 ID 를 쓴다`() {
        val response = MockHttpServletResponse()
        var inChain: String? = null
        TraceIdFilter(provider(tracerWith(SPAN_ID))).doFilter(
            MockHttpServletRequest("GET", "/api/me"),
            response,
        ) { _, _ -> inChain = MDC.get(TraceIds.MDC_KEY) }
        response.getHeader(TraceIds.HEADER) shouldBe SPAN_ID
        inChain shouldBe SPAN_ID
    }

    @Test
    fun `추적이 꺼져 있으면 새 값을 만들고 끝나면 MDC 를 비운다`() {
        val response = MockHttpServletResponse()
        var inChain: String? = null
        TraceIdFilter(provider(null)).doFilter(MockHttpServletRequest("GET", "/api/me"), response) { _, _ ->
            inChain = MDC.get(TraceIds.MDC_KEY)
        }
        val header = response.getHeader(TraceIds.HEADER)!!
        header shouldMatch Regex("^[0-9a-f]{32}$")
        inChain shouldBe header
        MDC.get(TraceIds.MDC_KEY) shouldBe null
    }

    @Test
    fun `no-op 스팬의 빈 값이나 모두 0 인 값은 쓰지 않는다`() {
        for (invalid in listOf("", "00000000000000000000000000000000", "ABC")) {
            val response = MockHttpServletResponse()
            TraceIdFilter(provider(tracerWith(invalid))).doFilter(MockHttpServletRequest("GET", "/api/me"), response) { _, _ -> }
            val header = response.getHeader(TraceIds.HEADER)!!
            header shouldNotBe invalid
            header shouldMatch Regex("^[0-9a-f]{32}$")
        }
    }

    @Test
    fun `추적 쪽이 넣어 둔 MDC 값은 끝나면 되돌린다`() {
        MDC.put(TraceIds.MDC_KEY, SPAN_ID)
        TraceIdFilter(
            provider(tracerWith(SPAN_ID)),
        ).doFilter(MockHttpServletRequest("GET", "/api/me"), MockHttpServletResponse()) { _, _ -> }
        MDC.get(TraceIds.MDC_KEY) shouldBe SPAN_ID
    }

    @Test
    fun `오류 디스패치는 첫 디스패치의 값을 다시 쓴다`() {
        val request = MockHttpServletRequest("GET", "/api/me")
        val first = MockHttpServletResponse()
        TraceIdFilter(provider(tracerWith(SPAN_ID))).doFilter(request, first) { _, _ -> }
        // 오류 디스패치 때는 서버 스팬 범위가 닫혀 현재 스팬이 없다
        request.dispatcherType = DispatcherType.ERROR
        val error = MockHttpServletResponse()
        TraceIdFilter(provider(null)).doFilter(request, error) { _, _ -> }
        error.getHeader(TraceIds.HEADER) shouldBe SPAN_ID
    }

    private companion object {
        const val SPAN_ID = "4bf92f3577b34da6a3ce929d0e0e4736"
    }
}
