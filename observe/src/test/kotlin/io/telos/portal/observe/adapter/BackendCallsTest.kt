package io.telos.portal.observe.adapter

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldNotContain
import io.telos.portal.common.http.ToolApiException
import io.telos.portal.observe.adapter.common.support.BackendCalls
import io.telos.portal.observe.domain.exception.ToolApiFailedException
import io.telos.portal.observe.domain.exception.ToolsBusyException
import org.junit.jupiter.api.Test
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** 관측 백엔드 호출 상한과 오류 변환 (계획 C-11): 실패는 502 로, 원문은 메시지에 싣지 않는다 */
class BackendCallsTest {
    @Test
    fun `도구 오류·연결 실패·응답 해석 실패는 모두 TOOL_API_FAILED 이고 원문이 없다`() {
        val calls = BackendCalls()
        shouldThrow<ToolApiFailedException> { calls.call { throw ToolApiException("GET", "/api/v1/query", 503) } }.message shouldBe
            "observability 호출에 실패했습니다 (HTTP 503)"
        shouldThrow<ToolApiFailedException> { calls.call { throw IOException("connect refused 10.0.0.1") } }.message!! shouldNotContain
            "10.0.0.1"
        shouldThrow<ToolApiFailedException> {
            calls.call { throw NumberFormatException("For input string: \"secret\"") }
        }.message!! shouldNotContain
            "secret"
    }

    @Test
    fun `동시 상한을 넘으면 TOOLS_BUSY, 끝나면 허가를 돌려준다`() {
        val calls = BackendCalls(permits = 1)
        val holding = CountDownLatch(1)
        val release = CountDownLatch(1)
        val t =
            Thread {
                calls.call {
                    holding.countDown()
                    release.await(5, TimeUnit.SECONDS)
                }
            }.apply { start() }
        holding.await(5, TimeUnit.SECONDS)
        shouldThrow<ToolsBusyException> { calls.call { 1 } }
        release.countDown()
        t.join()
        calls.call { 2 } shouldBe 2
    }
}
