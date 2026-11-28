package io.telos.portal.delivery.application

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import io.telos.portal.common.http.ToolApiException
import io.telos.portal.delivery.application.service.support.ToolCalls
import io.telos.portal.delivery.application.service.support.ToolFailures
import io.telos.portal.delivery.domain.exception.ToolApiFailedException
import org.junit.jupiter.api.Test

/** 도구 호출 실패 변환: 응답에는 역할 이름과 상태만, 로그 요약에는 원래 호출(메서드·경로·상태) */
class ToolCallsTest {
    @Test
    fun `도구 실패는 넘긴 역할 이름의 ToolApiFailedException 이고 로그 요약은 원래 호출을 가리킨다`() {
        val e =
            shouldThrow<ToolApiFailedException> {
                ToolCalls.call(ToolCalls.CI_ENGINE) { throw ToolApiException("GET", "/job/a/api/json", 503) }
            }
        e.message shouldBe "ci-engine 호출에 실패했습니다 (HTTP 503)"
        ToolFailures.summary(e) shouldBe "도구 API 실패: GET /job/a/api/json → HTTP 503"
    }

    @Test
    fun `원인이 없는 도메인 예외의 요약은 지금처럼 코드와 메시지다`() {
        ToolFailures.summary(ToolApiFailedException(ToolCalls.GITOPS_CD, null)) shouldBe "TOOL_API_FAILED: gitops-cd 호출에 실패했습니다"
    }

    @Test
    fun `성공하면 값을 그대로 준다`() {
        ToolCalls.call(ToolCalls.SOURCE_CONTROL) { 42 } shouldBe 42
    }
}
