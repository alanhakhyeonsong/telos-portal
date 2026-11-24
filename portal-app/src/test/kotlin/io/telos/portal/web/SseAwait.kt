package io.telos.portal.web

import org.springframework.test.web.servlet.MvcResult

private val END_EVENT = Regex("event:end\\ndata:\\{[^\\n]*\\}")

/**
 * SSE 응답에서 end 이벤트의 data 줄까지 다 쓰일 때를 기다린다. 스트림은 가상 스레드가 쓰므로 "event:end" 줄만 보고 멈추면
 * data 줄이 아직 없을 수 있다(느린 CI 빌드 Pod 에서 실측, 2026-11-24). 기본 15초
 */
fun MvcResult.awaitSseEnd(timeoutMillis: Long = 15_000): String {
    val deadline = System.nanoTime() + timeoutMillis * 1_000_000
    var body = response.contentAsString
    while (!END_EVENT.containsMatchIn(body) && System.nanoTime() < deadline) {
        Thread.sleep(50)
        body = response.contentAsString
    }
    return body
}
