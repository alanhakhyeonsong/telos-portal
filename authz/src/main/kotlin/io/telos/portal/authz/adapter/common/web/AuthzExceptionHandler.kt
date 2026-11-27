package io.telos.portal.authz.adapter.common.web

import io.telos.portal.authz.domain.exception.AuthzErrorCode
import io.telos.portal.authz.domain.exception.DomainException
import io.telos.portal.common.web.ApiProblems
import org.slf4j.LoggerFactory
import org.springframework.core.annotation.Order
import org.springframework.http.HttpStatus
import org.springframework.http.ProblemDetail
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.RestControllerAdvice

/**
 * 인가 모듈의 오류 응답 (CLAUDE.md §5-1, ADR 0023). 도메인 예외를 오류 코드 → HTTP 상태 표로 바꿔 problem+json 으로 답한다.
 * 컨트롤러 패키지로 묶지 않는다(다른 모듈 컨트롤러가 이 모듈 포트를 불러 난 예외도 받는다, 이 모듈의 sealed 예외만 잡는다).
 * 컨트롤러에는 예외 처리를 두지 않는다. 5xx 는 detail 을 고정 문구로 바꾸고 원래 메시지는 로그에만 남긴다
 */
@RestControllerAdvice
@Order(ApiProblems.MODULE_HANDLER_ORDER)
class AuthzExceptionHandler {
    @ExceptionHandler(DomainException::class)
    fun domain(e: DomainException): ProblemDetail {
        val status = status(e.code)
        if (status.is5xxServerError) {
            log.error("인가 처리 실패 code={} message={}", e.code, e.message)
            return ApiProblems.of(status, e.code.name, SERVER_ERROR_DETAIL)
        }
        log.debug("요청 거부 code={} message={}", e.code, e.message)
        return ApiProblems.of(status, e.code.name, e.message ?: e.code.name)
    }

    private fun status(code: AuthzErrorCode): HttpStatus =
        when (code) {
            AuthzErrorCode.INVALID_IDENTITY -> HttpStatus.UNAUTHORIZED
            AuthzErrorCode.INVALID_RESOURCE -> HttpStatus.BAD_REQUEST
            AuthzErrorCode.INVALID_POLICY -> HttpStatus.INTERNAL_SERVER_ERROR
            AuthzErrorCode.ACCESS_DENIED -> HttpStatus.FORBIDDEN
            AuthzErrorCode.NOT_FOUND -> HttpStatus.NOT_FOUND
            AuthzErrorCode.ENVIRONMENT_NOT_FOUND -> HttpStatus.NOT_FOUND
        }

    private companion object {
        val log = LoggerFactory.getLogger(AuthzExceptionHandler::class.java)
        const val SERVER_ERROR_DETAIL = "인가 정책을 처리하지 못했습니다"
    }
}
