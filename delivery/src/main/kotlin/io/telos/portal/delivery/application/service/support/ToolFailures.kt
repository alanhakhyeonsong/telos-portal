package io.telos.portal.delivery.application.service.support

import io.telos.portal.common.http.ToolApiException
import io.telos.portal.delivery.domain.exception.DomainException

/**
 * 조회 실패 요약 (CLAUDE.md §5 오류). 도구 클라이언트 예외는 메서드·경로·HTTP 상태, 우리가 쓴 도메인 예외는 메시지, 그 밖은 클래스 이름뿐이다.
 * 서드파티 예외 메시지(도구 응답 본문, 비밀값이 섞일 수 있다)는 넣지 않는다
 */
object ToolFailures {
    private const val MAX_MESSAGE = 300
    private const val MAX_CAUSES = 5

    fun summary(e: RuntimeException): String =
        when (e) {
            is ToolApiException -> tool(e)
            // ToolCalls 가 바꾼 실패는 원래 호출(메서드·경로·상태)로 요약한다. 주기 조회 로그가 바뀌기 전과 같게 남는다
            is DomainException -> (e.cause as? ToolApiException)?.let(::tool) ?: "${e.code}: ${e.message}"
            else -> "도구 API 실패: ${e.javaClass.simpleName} (상세는 포털 로그)"
        }.take(MAX_MESSAGE)

    private fun tool(e: ToolApiException) = "도구 API 실패: ${e.method} ${e.path} → HTTP ${e.status}"

    /** 원인 체인의 클래스 이름. 메시지는 넣지 않는다 */
    fun causes(e: Throwable): String =
        generateSequence(e) { it.cause?.takeIf { c -> c !== it } }
            .take(MAX_CAUSES)
            .joinToString(" <- ") { it.javaClass.name }
}
