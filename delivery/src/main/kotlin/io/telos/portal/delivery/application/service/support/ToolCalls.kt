package io.telos.portal.delivery.application.service.support

import io.telos.portal.common.http.ToolApiException
import io.telos.portal.delivery.domain.exception.ToolApiFailedException

/**
 * 도구 호출 실패를 역할 이름이 붙은 ToolApiFailedException(502)으로 바꾼다 (CLAUDE.md §5-1).
 * 역할은 호출마다 그 도구의 것을 넘긴다. 한 유스케이스가 여러 도구를 부를 때 역할 하나로 묶으면 오류 문구가 다른 도구를 가리킨다
 */
object ToolCalls {
    const val SOURCE_CONTROL = "source-control"
    const val GITOPS_CD = "gitops-cd"
    const val CI_ENGINE = "ci-engine"
    const val RUNTIME = "runtime"

    fun <T> call(
        role: String,
        block: () -> T,
    ): T =
        try {
            block()
        } catch (e: ToolApiException) {
            throw ToolApiFailedException(role, e.status, e)
        }
}
