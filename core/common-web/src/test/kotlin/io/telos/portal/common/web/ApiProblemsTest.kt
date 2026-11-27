package io.telos.portal.common.web

import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldMatch
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.slf4j.MDC
import org.springframework.http.HttpStatus

class ApiProblemsTest {
    @AfterEach
    fun clear() = MDC.clear()

    @Test
    fun `오류 코드와 추적 ID 를 확장 필드로 싣는다`() {
        MDC.put(TraceIds.MDC_KEY, "4bf92f3577b34da6a3ce929d0e0e4736")
        val p = ApiProblems.of(HttpStatus.BAD_REQUEST, "INVALID_RESOURCE", "TRN 형식이 아니다")
        p.status shouldBe 400
        p.title shouldBe "Bad Request"
        p.detail shouldBe "TRN 형식이 아니다"
        p.properties!![ApiProblems.CODE] shouldBe "INVALID_RESOURCE"
        p.properties!![ApiProblems.TRACE_ID] shouldBe "4bf92f3577b34da6a3ce929d0e0e4736"
    }

    @Test
    fun `추적 ID 가 없으면 필드를 싣지 않는다`() {
        ApiProblems.of(HttpStatus.NOT_FOUND, "NOT_FOUND", "없다").properties!!.containsKey(ApiProblems.TRACE_ID) shouldBe false
    }

    @Test
    fun `추적 ID 는 소문자 16진수 32자`() {
        TraceIds.newId() shouldMatch Regex("^[0-9a-f]{32}$")
    }

    @Test
    fun `필드별 입력 오류는 errors 확장 필드로 싣는다`() {
        val p =
            ApiProblems.withFieldErrors(
                ApiProblems.of(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "입력 값이 규칙에 맞지 않습니다"),
                listOf(FieldProblem("id", "42자 이하여야 합니다")),
            )
        p.properties!![ApiProblems.ERRORS] shouldBe listOf(FieldProblem("id", "42자 이하여야 합니다"))
        p.properties!![ApiProblems.CODE] shouldBe "VALIDATION_FAILED"
    }
}
