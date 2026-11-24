package io.telos.portal.common.web

import org.springframework.http.HttpStatusCode
import org.springframework.http.ProblemDetail

/**
 * 포털 API 오류 본문 (RFC 9457 problem+json, ADR 0023, CLAUDE.md §5-1).
 * 표준 필드(type, title, status, detail, instance)에 확장 필드 code(오류 코드)와 traceId(추적 ID)를 더한다.
 * 화면은 code 로 분기하고 detail 은 사람에게 보여 준다. detail 에 외부 도구 응답 원문·비밀값·내부 경로를 넣지 않는다
 */
object ApiProblems {
    /** 오류 코드 확장 필드. 값은 UPPER_SNAKE_CASE 다 */
    const val CODE = "code"

    /** 추적 ID 확장 필드. 같은 값이 응답 헤더 X-Trace-Id 와 로그에 있다 */
    const val TRACE_ID = "traceId"

    /**
     * 업무 모듈 예외 처리기의 순서. 실행 모듈의 공통 처리기(가장 낮은 순서)보다 먼저 골라야
     * 공통 처리기의 Exception 처리가 도메인 예외를 가로채지 않는다
     */
    const val MODULE_HANDLER_ORDER = 0

    fun of(
        status: HttpStatusCode,
        code: String,
        detail: String,
    ): ProblemDetail =
        ProblemDetail.forStatusAndDetail(status, detail).apply {
            setProperty(CODE, code)
            TraceIds.current()?.let { setProperty(TRACE_ID, it) }
        }
}
