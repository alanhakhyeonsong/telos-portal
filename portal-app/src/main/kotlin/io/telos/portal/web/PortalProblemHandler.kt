package io.telos.portal.web

import io.telos.portal.common.web.ApiProblems
import io.telos.portal.common.web.Cursors
import io.telos.portal.common.web.InvalidPageRequestException
import io.telos.portal.common.web.TraceIds
import org.slf4j.LoggerFactory
import org.springframework.core.Ordered
import org.springframework.core.annotation.Order
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.http.HttpStatusCode
import org.springframework.http.ProblemDetail
import org.springframework.http.ResponseEntity
import org.springframework.security.access.AccessDeniedException
import org.springframework.security.core.AuthenticationException
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.RestControllerAdvice
import org.springframework.web.context.request.WebRequest
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler

/**
 * 실행 모듈의 공통 오류 응답 (CLAUDE.md §5-1, ADR 0023). 도메인 모듈 처리기(ApiProblems.MODULE_HANDLER_ORDER)가 못 잡은 것만 온다.
 * - Spring MVC 표준 예외(없는 경로, 메서드, 파라미터 형식 등): problem+json, code 는 HTTP 상태 이름(NOT_FOUND 등), detail 은 고정 문구
 * - 목록 limit·cursor 규칙 위반: 400 INVALID_PAGE_REQUEST
 * - 그 밖의 예외: 500 INTERNAL_ERROR. 원문은 로그에만 남긴다
 * 보안 예외는 다시 던져 보안 필터(ApiSecurityProblems)가 401·403 으로 답하게 한다
 */
@RestControllerAdvice
@Order(Ordered.LOWEST_PRECEDENCE)
class PortalProblemHandler : ResponseEntityExceptionHandler() {
    override fun handleExceptionInternal(
        ex: Exception,
        body: Any?,
        headers: HttpHeaders,
        statusCode: HttpStatusCode,
        request: WebRequest,
    ): ResponseEntity<Any>? {
        if (statusCode.is5xxServerError) {
            log.error("MVC 처리 실패 status={} error={}", statusCode.value(), ex.javaClass.name, ex)
        } else {
            log.debug("요청 거부 status={} error={} message={}", statusCode.value(), ex.javaClass.simpleName, ex.message)
        }
        val problem = ApiProblems.of(statusCode, codeOf(statusCode), detailOf(statusCode))
        (body as? ProblemDetail)?.instance?.let { problem.instance = it }
        return super.handleExceptionInternal(ex, problem, headers, statusCode, request)
    }

    /** 목록 limit·cursor 규칙 위반 (core/common-web PageRequests·Cursors). 도메인 모듈마다 처리하지 않고 여기서 한 번 받는다 */
    @ExceptionHandler(InvalidPageRequestException::class)
    fun invalidPage(e: InvalidPageRequestException): ProblemDetail {
        log.debug("요청 거부 code={} message={}", InvalidPageRequestException.CODE, e.message)
        return ApiProblems.of(HttpStatus.BAD_REQUEST, InvalidPageRequestException.CODE, e.message ?: Cursors.INVALID)
    }

    @ExceptionHandler(Exception::class)
    fun unexpected(e: Exception): ProblemDetail {
        if (e is AccessDeniedException || e is AuthenticationException) throw e
        log.error("처리하지 못한 예외 traceId={} error={}", TraceIds.current(), e.javaClass.name, e)
        return ApiProblems.of(HttpStatus.INTERNAL_SERVER_ERROR, INTERNAL_ERROR, "요청을 처리하지 못했습니다")
    }

    private fun codeOf(status: HttpStatusCode): String = HttpStatus.resolve(status.value())?.name ?: "HTTP_${status.value()}"

    private fun detailOf(status: HttpStatusCode): String =
        when (status.value()) {
            HttpStatus.BAD_REQUEST.value() -> "요청 형식이 올바르지 않습니다"
            HttpStatus.NOT_FOUND.value() -> "요청한 경로가 없습니다"
            HttpStatus.METHOD_NOT_ALLOWED.value() -> "이 경로에서 허용하지 않는 메서드입니다"
            HttpStatus.NOT_ACCEPTABLE.value() -> "응답 형식을 맞출 수 없습니다"
            HttpStatus.UNSUPPORTED_MEDIA_TYPE.value() -> "요청 본문 형식을 지원하지 않습니다"
            else -> HttpStatus.resolve(status.value())?.reasonPhrase ?: "요청을 처리하지 못했습니다"
        }

    companion object {
        private val log = LoggerFactory.getLogger(PortalProblemHandler::class.java)
        const val INTERNAL_ERROR = "INTERNAL_ERROR"
    }
}
