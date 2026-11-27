package io.telos.portal.observe.adapter.common.web

import io.telos.portal.common.web.ApiProblems
import io.telos.portal.observe.domain.exception.DomainException
import io.telos.portal.observe.domain.exception.ObserveErrorCode
import org.slf4j.LoggerFactory
import org.springframework.core.annotation.Order
import org.springframework.http.HttpStatus
import org.springframework.http.ProblemDetail
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.RestControllerAdvice

/** 관측 연계 모듈의 오류 응답 (CLAUDE.md §5-1, ADR 0023). 이 모듈의 sealed 예외만 잡는다 */
@RestControllerAdvice
@Order(ApiProblems.MODULE_HANDLER_ORDER)
class ObserveExceptionHandler {
    @ExceptionHandler(DomainException::class)
    fun domain(e: DomainException): ProblemDetail {
        log.debug("요청 거부 code={} message={}", e.code, e.message)
        return ApiProblems.of(status(e.code), e.code.name, e.message ?: e.code.name)
    }

    private fun status(code: ObserveErrorCode): HttpStatus =
        when (code) {
            ObserveErrorCode.INVALID_ALERT_PAYLOAD -> HttpStatus.BAD_REQUEST
            ObserveErrorCode.PAYLOAD_TOO_LARGE -> HttpStatus.CONTENT_TOO_LARGE
            ObserveErrorCode.INVALID_IDENTIFIER -> HttpStatus.BAD_REQUEST
            ObserveErrorCode.INVALID_TIME_RANGE -> HttpStatus.BAD_REQUEST
            ObserveErrorCode.INVALID_FILTER -> HttpStatus.BAD_REQUEST
            ObserveErrorCode.PANEL_NOT_FOUND -> HttpStatus.NOT_FOUND
            ObserveErrorCode.TRACE_NOT_FOUND -> HttpStatus.NOT_FOUND
            ObserveErrorCode.DELIVERY_NOT_FOUND -> HttpStatus.NOT_FOUND
            ObserveErrorCode.NOT_DEPLOYED -> HttpStatus.CONFLICT
            ObserveErrorCode.TOOL_API_FAILED -> HttpStatus.BAD_GATEWAY
            ObserveErrorCode.OBSERVE_DISABLED -> HttpStatus.SERVICE_UNAVAILABLE
            ObserveErrorCode.TOOLS_BUSY -> HttpStatus.SERVICE_UNAVAILABLE
        }

    private companion object {
        val log = LoggerFactory.getLogger(ObserveExceptionHandler::class.java)
    }
}
