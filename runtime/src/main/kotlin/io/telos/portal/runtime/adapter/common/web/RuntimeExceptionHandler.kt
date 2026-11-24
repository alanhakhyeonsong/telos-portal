package io.telos.portal.runtime.adapter.common.web

import io.telos.portal.common.web.ApiProblems
import io.telos.portal.runtime.domain.exception.DomainException
import io.telos.portal.runtime.domain.exception.RuntimeErrorCode
import org.slf4j.LoggerFactory
import org.springframework.core.annotation.Order
import org.springframework.http.HttpStatus
import org.springframework.http.ProblemDetail
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.RestControllerAdvice

/** 런타임 조회 모듈의 오류 응답 (CLAUDE.md §5-1, ADR 0023). 이 모듈의 sealed 예외만 잡는다 */
@RestControllerAdvice
@Order(ApiProblems.MODULE_HANDLER_ORDER)
class RuntimeExceptionHandler {
    @ExceptionHandler(DomainException::class)
    fun domain(e: DomainException): ProblemDetail {
        log.debug("요청 거부 code={} message={}", e.code, e.message)
        return ApiProblems.of(status(e.code), e.code.name, e.message ?: e.code.name)
    }

    private fun status(code: RuntimeErrorCode): HttpStatus =
        when (code) {
            RuntimeErrorCode.INVALID_IDENTIFIER -> HttpStatus.BAD_REQUEST
            RuntimeErrorCode.ENVIRONMENT_NOT_FOUND -> HttpStatus.NOT_FOUND
            RuntimeErrorCode.POD_NOT_FOUND -> HttpStatus.NOT_FOUND
            RuntimeErrorCode.TOOL_API_FAILED -> HttpStatus.BAD_GATEWAY
            RuntimeErrorCode.TOOLS_BUSY -> HttpStatus.SERVICE_UNAVAILABLE
            RuntimeErrorCode.TOOLS_DISABLED -> HttpStatus.SERVICE_UNAVAILABLE
        }

    private companion object {
        val log = LoggerFactory.getLogger(RuntimeExceptionHandler::class.java)
    }
}
