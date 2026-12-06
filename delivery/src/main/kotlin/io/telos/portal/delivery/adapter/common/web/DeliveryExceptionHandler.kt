package io.telos.portal.delivery.adapter.common.web

import io.telos.portal.common.web.ApiProblems
import io.telos.portal.common.web.FieldProblem
import io.telos.portal.delivery.domain.exception.DeliveryErrorCode
import io.telos.portal.delivery.domain.exception.DomainException
import io.telos.portal.delivery.domain.exception.RegistrationInProgressException
import io.telos.portal.delivery.domain.exception.TenantIdConflictException
import io.telos.portal.delivery.domain.exception.TenantRegistrationInvalidException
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
        val problem = ApiProblems.of(status, e.code.name, e.message ?: e.code.name)
        // 화면이 다음 행동을 고르는 데 필요한 값만 확장 필드로 싣는다 (팀 등록 API 계약)
        when (e) {
            is TenantRegistrationInvalidException ->
                ApiProblems.withFieldErrors(
                    problem,
                    e.violations.map { FieldProblem(it.field, it.message) },
                )
            is RegistrationInProgressException -> problem.setProperty(PULL_REQUEST_URL, e.pullRequestUrl)
            is TenantIdConflictException -> problem.setProperty(CONFLICTING_TENANT, e.conflictingTenant)
            else -> Unit
        }
        return problem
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
            DeliveryErrorCode.VALIDATION_FAILED -> HttpStatus.BAD_REQUEST
            DeliveryErrorCode.TENANT_EXISTS -> HttpStatus.CONFLICT
            DeliveryErrorCode.REGISTRATION_IN_PROGRESS -> HttpStatus.CONFLICT
            DeliveryErrorCode.TENANT_ID_CONFLICT -> HttpStatus.CONFLICT
            DeliveryErrorCode.TENANT_ID_RESERVED -> HttpStatus.CONFLICT
            DeliveryErrorCode.CATALOG_WRITE_UNAVAILABLE -> HttpStatus.SERVICE_UNAVAILABLE
            DeliveryErrorCode.SCM_API_FAILED -> HttpStatus.BAD_GATEWAY
            DeliveryErrorCode.TENANT_NOT_FOUND -> HttpStatus.NOT_FOUND
            DeliveryErrorCode.ROLLOUT_REQUEST_INVALID -> HttpStatus.BAD_REQUEST
            DeliveryErrorCode.ROLLOUT_STATE_CONFLICT -> HttpStatus.CONFLICT
            DeliveryErrorCode.ROLLOUT_IN_PROGRESS -> HttpStatus.CONFLICT
            DeliveryErrorCode.ROLLOUT_SCALE_DOWN_PENDING -> HttpStatus.CONFLICT
            DeliveryErrorCode.STRATEGY_NOT_SUPPORTED -> HttpStatus.UNPROCESSABLE_CONTENT
            DeliveryErrorCode.CHART_VERSION_UNSUPPORTED -> HttpStatus.UNPROCESSABLE_CONTENT
        }

    private companion object {
        val log = LoggerFactory.getLogger(DeliveryExceptionHandler::class.java)
        const val PULL_REQUEST_URL = "pullRequestUrl"
        const val CONFLICTING_TENANT = "conflictingTenant"
    }
}
