package io.telos.portal.authz.adapter.common.web

import io.kotest.matchers.shouldBe
import io.telos.portal.authz.domain.exception.EnvironmentNotFoundException
import io.telos.portal.authz.domain.exception.ForbiddenResourceException
import io.telos.portal.authz.domain.exception.InvalidIdentityException
import io.telos.portal.authz.domain.exception.InvalidPolicyException
import io.telos.portal.authz.domain.exception.InvalidResourceException
import io.telos.portal.authz.domain.exception.ResourceNotFoundException
import org.junit.jupiter.api.Test

/** 오류 코드 → HTTP 상태 표 (CLAUDE.md §5-1). 표에 빠진 코드는 when 이 컴파일에서 막는다 */
class AuthzExceptionHandlerTest {
    private val handler = AuthzExceptionHandler()

    @Test
    fun `도메인 예외는 오류 코드에 맞는 상태와 code 로 답한다`() {
        handler.domain(InvalidIdentityException("x")).let {
            it.status shouldBe 401
            it.properties!!["code"] shouldBe "INVALID_IDENTITY"
        }
        handler.domain(InvalidResourceException("TRN 형식이 아니다")).let {
            it.status shouldBe 400
            it.detail shouldBe "TRN 형식이 아니다"
        }
        handler.domain(ForbiddenResourceException()).let {
            it.status shouldBe 403
            it.properties!!["code"] shouldBe "ACCESS_DENIED"
        }
        handler.domain(ResourceNotFoundException()).let {
            it.status shouldBe 404
            it.properties!!["code"] shouldBe "NOT_FOUND"
            it.detail shouldBe "리소스를 찾을 수 없습니다"
        }
        handler.domain(EnvironmentNotFoundException()).let {
            it.status shouldBe 404
            it.properties!!["code"] shouldBe "ENVIRONMENT_NOT_FOUND"
        }
    }

    @Test
    fun `5xx 는 내부 메시지를 내보내지 않는다`() {
        val p = handler.domain(InvalidPolicyException("roles/viewer.yaml: 상속 순환"))
        p.status shouldBe 500
        p.properties!!["code"] shouldBe "INVALID_POLICY"
        p.detail shouldBe "인가 정책을 처리하지 못했습니다"
    }
}
