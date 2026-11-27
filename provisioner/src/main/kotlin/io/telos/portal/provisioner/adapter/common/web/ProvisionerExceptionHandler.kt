package io.telos.portal.provisioner.adapter.common.web

import io.telos.portal.common.web.ApiProblems
import io.telos.portal.provisioner.domain.exception.DomainException
import io.telos.portal.provisioner.domain.exception.ProvisionerErrorCode
import io.telos.portal.provisioner.domain.exception.ReconcileInProgressException
import org.slf4j.LoggerFactory
import org.springframework.core.annotation.Order
import org.springframework.http.HttpStatus
import org.springframework.http.ProblemDetail
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.RestControllerAdvice

/**
 * 프로비저너 모듈의 오류 응답 (CLAUDE.md §5-1, ADR 0023). 도메인 예외를 오류 코드 → HTTP 상태 표로 바꿔 problem+json 으로 답한다.
 * 대조 단계 실패는 예외가 아니라 대조 보고서(422)로 나가므로, 여기로 오는 것은 요청 처리 중 바로 던진 예외다.
 * 컨트롤러 패키지로 묶지 않는다. 다른 모듈 컨트롤러가 이 모듈 포트를 불러 난 예외도 여기서 받는다(이 모듈의 sealed 예외만 잡는다).
 * 5xx 는 detail 을 고정 문구로 바꾸고 원래 메시지는 로그에만 남긴다
 */
@RestControllerAdvice
@Order(ApiProblems.MODULE_HANDLER_ORDER)
class ProvisionerExceptionHandler {
    @ExceptionHandler(DomainException::class)
    fun domain(e: DomainException): ProblemDetail {
        val status = status(e.code)
        if (status.is5xxServerError && status != HttpStatus.SERVICE_UNAVAILABLE) {
            log.error("프로비저너 처리 실패 code={} message={}", e.code, e.message)
            val detail = if (status == HttpStatus.BAD_GATEWAY) TOOL_ERROR_DETAIL else SERVER_ERROR_DETAIL
            return ApiProblems.of(status, e.code.name, detail)
        }
        val problem = ApiProblems.of(status, e.code.name, e.message ?: e.code.name)
        // 적용 잠금 보유자 (화면·provision.sh 가 보인다). 비밀값이 아니다
        if (e is ReconcileInProgressException && e.holder != null) problem.setProperty(HOLDER, e.holder)
        return problem
    }

    internal fun status(code: ProvisionerErrorCode): HttpStatus =
        when (code) {
            ProvisionerErrorCode.INVALID_IDENTIFIER -> HttpStatus.BAD_REQUEST
            ProvisionerErrorCode.CATALOG_INVALID -> HttpStatus.INTERNAL_SERVER_ERROR
            ProvisionerErrorCode.TENANT_NOT_FOUND -> HttpStatus.NOT_FOUND
            ProvisionerErrorCode.APP_OWNER_MISMATCH,
            ProvisionerErrorCode.BUILD_NAMESPACE_NOT_READY,
            ProvisionerErrorCode.SCM_APP_NOT_INSTALLED,
            ProvisionerErrorCode.BRANCH_NOT_PROTECTED,
            ProvisionerErrorCode.CI_ENGINE_NOT_READY,
            ProvisionerErrorCode.RECONCILE_IN_PROGRESS,
            -> HttpStatus.CONFLICT
            ProvisionerErrorCode.SOURCE_REPOSITORY_INVALID -> HttpStatus.UNPROCESSABLE_CONTENT
            ProvisionerErrorCode.PROVISIONER_DISABLED,
            ProvisionerErrorCode.PROVISIONER_UNAVAILABLE,
            -> HttpStatus.SERVICE_UNAVAILABLE
            ProvisionerErrorCode.TOOL_API_FAILED -> HttpStatus.BAD_GATEWAY
        }

    private companion object {
        val log = LoggerFactory.getLogger(ProvisionerExceptionHandler::class.java)
        const val HOLDER = "holder"
        const val TOOL_ERROR_DETAIL = "하위 도구 호출에 실패했습니다"
        const val SERVER_ERROR_DETAIL = "프로비저너가 요청을 처리하지 못했습니다"
    }
}
