package io.telos.portal.web

import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.slf4j.LoggerFactory
import org.springframework.http.HttpStatus
import org.springframework.security.access.AccessDeniedException
import org.springframework.security.core.AuthenticationException
import org.springframework.security.web.AuthenticationEntryPoint
import org.springframework.security.web.access.AccessDeniedHandler
import org.springframework.security.web.csrf.CsrfException
import org.springframework.stereotype.Component

/**
 * 보안 필터의 401·403 을 problem+json 으로 답한다 (CLAUDE.md §5-1 오류 코드 표).
 * - 401 UNAUTHENTICATED: /api 미인증 (로그인 페이지로 보내지 않는다)
 * - 403 CSRF_INVALID: 상태를 바꾸는 요청에 CSRF 토큰이 없거나 틀렸다
 * - 403 ACCESS_DENIED: 그 밖의 거부 (포털 API 밖 경로 등)
 *
 * 거부마다 INFO 로그 한 줄을 남긴다(상태, 코드, 메서드, 경로. 쿼리·사용자·토큰 값은 남기지 않는다). 로그 줄의 추적 ID(MDC, TraceIdFilter)가
 * 응답 X-Trace-Id 와 같아서, 관측 점검(telos-platform verify-observe 8번)이 요청 하나로 트레이스·로그를 함께 확인한다.
 * 포털을 아무도 쓰지 않는 시간대에도 점검이 시간 창에 기대지 않게 하려는 것이다 (계획 infra-solver-backup-drift V)
 */
@Component
class ApiSecurityProblems(
    private val writer: ProblemWriter,
) : AuthenticationEntryPoint,
    AccessDeniedHandler {
    override fun commence(
        request: HttpServletRequest,
        response: HttpServletResponse,
        e: AuthenticationException,
    ) {
        logRejected(request, HttpStatus.UNAUTHORIZED, UNAUTHENTICATED)
        writer.write(request, response, HttpStatus.UNAUTHORIZED, UNAUTHENTICATED, "로그인이 필요합니다")
    }

    override fun handle(
        request: HttpServletRequest,
        response: HttpServletResponse,
        e: AccessDeniedException,
    ) = if (e is CsrfException) {
        logRejected(request, HttpStatus.FORBIDDEN, CSRF_INVALID)
        writer.write(request, response, HttpStatus.FORBIDDEN, CSRF_INVALID, "요청을 확인할 수 없습니다. 화면을 새로 고친 뒤 다시 시도하세요")
    } else {
        logRejected(request, HttpStatus.FORBIDDEN, ACCESS_DENIED)
        writer.write(request, response, HttpStatus.FORBIDDEN, ACCESS_DENIED, "이 작업을 할 권한이 없습니다")
    }

    private fun logRejected(
        request: HttpServletRequest,
        status: HttpStatus,
        code: String,
    ) = log.info("보안 거부 status={} code={} method={} path={}", status.value(), code, request.method, request.requestURI.take(PATH_LOG_MAX))

    companion object {
        private val log = LoggerFactory.getLogger(ApiSecurityProblems::class.java)

        /** 공개 포털이라 스캐너 요청도 이 로그가 된다. 줄 크기를 묶는다 */
        private const val PATH_LOG_MAX = 256
        const val UNAUTHENTICATED = "UNAUTHENTICATED"
        const val CSRF_INVALID = "CSRF_INVALID"
        const val ACCESS_DENIED = "ACCESS_DENIED"
    }
}
