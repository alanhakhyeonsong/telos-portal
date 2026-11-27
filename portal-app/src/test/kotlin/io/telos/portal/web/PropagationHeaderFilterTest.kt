package io.telos.portal.web

import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.shouldBe
import jakarta.servlet.http.HttpServletRequest
import org.junit.jupiter.api.Test
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.mock.web.MockHttpServletResponse

/** 들어오는 추적 전파 헤더를 가린다 (ADR 0023 2026-11-27 갱신). 다른 헤더는 그대로다 */
class PropagationHeaderFilterTest {
    private fun filtered(request: MockHttpServletRequest): HttpServletRequest {
        var seen: HttpServletRequest? = null
        PropagationHeaderFilter().doFilter(request, MockHttpServletResponse()) { r, _ -> seen = r as HttpServletRequest }
        return seen!!
    }

    @Test
    fun `W3C·B3 전파 헤더는 대소문자와 관계없이 보이지 않는다`() {
        val request =
            MockHttpServletRequest("GET", "/api/me").apply {
                addHeader("TraceParent", "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01")
                addHeader("tracestate", "a=b")
                addHeader("baggage", "k=v")
                addHeader("b3", "x")
                addHeader("X-B3-TraceId", "x")
                addHeader("Accept", "application/json")
            }
        val seen = filtered(request)
        for (name in listOf("traceparent", "TRACEPARENT", "tracestate", "baggage", "b3", "x-b3-traceid")) {
            seen.getHeader(name) shouldBe null
            seen.getHeaders(name).hasMoreElements() shouldBe false
        }
        seen.headerNames.toList() shouldContainExactlyInAnyOrder listOf("Accept")
        seen.getHeader("Accept") shouldBe "application/json"
    }

    @Test
    fun `전파 헤더가 없으면 요청을 감싸지 않는다`() {
        val request = MockHttpServletRequest("GET", "/api/me").apply { addHeader("Accept", "application/json") }
        (filtered(request) === request) shouldBe true
    }
}
