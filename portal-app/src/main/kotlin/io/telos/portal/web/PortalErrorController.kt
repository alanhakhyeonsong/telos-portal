package io.telos.portal.web

import io.telos.portal.common.web.ApiProblems
import jakarta.servlet.RequestDispatcher
import jakarta.servlet.http.HttpServletRequest
import org.slf4j.LoggerFactory
import org.springframework.boot.webmvc.error.ErrorController
import org.springframework.http.HttpStatus
import org.springframework.http.ProblemDetail
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

/**
 * 컨테이너 오류 디스패치(/error)를 problem+json 으로 답한다 (CLAUDE.md §5-1). MVC 밖에서 난 오류가 여기로 온다:
 * 방화벽이 거부한 URL(RequestRejectedException → 400), 필터에서 난 예외(세션 저장소 장애 등 → 500).
 * Boot 기본 BasicErrorController({timestamp, status, error, path})를 대신한다. 원래 예외 원문은 내보내지 않는다
 */
@RestController
class PortalErrorController : ErrorController {
    @RequestMapping("\${server.error.path:/error}")
    fun error(request: HttpServletRequest): ProblemDetail {
        val status =
            (request.getAttribute(RequestDispatcher.ERROR_STATUS_CODE) as? Int)?.let(HttpStatus::resolve)
                ?: HttpStatus.INTERNAL_SERVER_ERROR
        val path = request.getAttribute(RequestDispatcher.ERROR_REQUEST_URI) as? String
        if (status.is5xxServerError) {
            val e = request.getAttribute(RequestDispatcher.ERROR_EXCEPTION) as? Throwable
            log.error("필터 단계 오류 status={} path={} error={}", status.value(), path, e?.javaClass?.name, e)
        }
        val detail = if (status.is5xxServerError) "요청을 처리하지 못했습니다" else "요청을 처리할 수 없습니다"
        val code = if (status == HttpStatus.INTERNAL_SERVER_ERROR) PortalProblemHandler.INTERNAL_ERROR else status.name
        return ApiProblems.of(status, code, detail).apply { path?.let { instance = java.net.URI.create(it) } }
    }

    private companion object {
        val log = LoggerFactory.getLogger(PortalErrorController::class.java)
    }
}
