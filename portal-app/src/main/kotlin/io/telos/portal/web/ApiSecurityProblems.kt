package io.telos.portal.web

import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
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
    ) = writer.write(request, response, HttpStatus.UNAUTHORIZED, UNAUTHENTICATED, "로그인이 필요합니다")

    override fun handle(
        request: HttpServletRequest,
        response: HttpServletResponse,
        e: AccessDeniedException,
    ) = if (e is CsrfException) {
        writer.write(request, response, HttpStatus.FORBIDDEN, CSRF_INVALID, "요청을 확인할 수 없습니다. 화면을 새로 고친 뒤 다시 시도하세요")
    } else {
        writer.write(request, response, HttpStatus.FORBIDDEN, ACCESS_DENIED, "이 작업을 할 권한이 없습니다")
    }

    companion object {
        const val UNAUTHENTICATED = "UNAUTHENTICATED"
        const val CSRF_INVALID = "CSRF_INVALID"
        const val ACCESS_DENIED = "ACCESS_DENIED"
    }
}
