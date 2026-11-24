package io.telos.portal.delivery.adapter.common.web

import io.telos.portal.common.web.ApiProblems
import io.telos.portal.delivery.domain.exception.DeliveryErrorCode
import io.telos.portal.delivery.domain.exception.DomainException
import org.slf4j.LoggerFactory
import org.springframework.core.annotation.Order
import org.springframework.http.HttpStatus
import org.springframework.http.ProblemDetail
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.RestControllerAdvice

/**
 * 배포 기록 모듈의 오류 응답 (CLAUDE.md §5-1, ADR 0023). 도메인 예외를 오류 코드 → HTTP 상태 표로 바꿔 problem+json 으로 답한다.
 * 컨트롤러 패키지로 묶지 않는다(이 모듈의 sealed 예외만 잡는다)
 */
@RestControllerAdvice
@Order(ApiProblems.MODULE_HANDLER_ORDER)
class DeliveryExceptionHandler {
    @ExceptionHandler(DomainException::class)
    fun domain(e: DomainException): ProblemDetail {
        val status = status(e.code)
        log.debug("요청 거부 code={} message={}", e.code, e.message)
        return ApiProblems.of(status, e.code.name, e.message ?: e.code.name)
    }

    private fun status(code: DeliveryErrorCode): HttpStatus =
        when (code) {
            DeliveryErrorCode.INVALID_IDENTIFIER -> HttpStatus.BAD_REQUEST
            DeliveryErrorCode.DELIVERY_NOT_FOUND -> HttpStatus.NOT_FOUND
            DeliveryErrorCode.CONCURRENT_UPDATE -> HttpStatus.CONFLICT
            DeliveryErrorCode.TOOLS_DISABLED -> HttpStatus.SERVICE_UNAVAILABLE
            DeliveryErrorCode.BUILD_NOT_FOUND -> HttpStatus.NOT_FOUND
            DeliveryErrorCode.TOOL_API_FAILED -> HttpStatus.BAD_GATEWAY
            DeliveryErrorCode.TOOLS_BUSY -> HttpStatus.SERVICE_UNAVAILABLE
            DeliveryErrorCode.APP_NOT_FOUND -> HttpStatus.NOT_FOUND
            DeliveryErrorCode.NO_ROLLBACK_TARGET -> HttpStatus.CONFLICT
            DeliveryErrorCode.ROLLBACK_CONFLICT -> HttpStatus.CONFLICT
            DeliveryErrorCode.CONNECT_REQUEST_INVALID -> HttpStatus.BAD_REQUEST
            DeliveryErrorCode.APP_ALREADY_CONNECTED -> HttpStatus.CONFLICT
            DeliveryErrorCode.CONNECT_IN_PROGRESS -> HttpStatus.CONFLICT
            DeliveryErrorCode.GITOPS_REPOSITORY_MISSING -> HttpStatus.CONFLICT
            DeliveryErrorCode.CONNECTION_NOT_FOUND -> HttpStatus.NOT_FOUND
        }

    private companion object {
        val log = LoggerFactory.getLogger(DeliveryExceptionHandler::class.java)
    }
}
