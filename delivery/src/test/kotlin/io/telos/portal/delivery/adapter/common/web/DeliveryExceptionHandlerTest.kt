package io.telos.portal.delivery.adapter.common.web

import io.kotest.matchers.shouldBe
import io.telos.portal.delivery.domain.exception.ConcurrentUpdateException
import io.telos.portal.delivery.domain.exception.DeliveryNotFoundException
import io.telos.portal.delivery.domain.exception.InvalidIdentifierException
import org.junit.jupiter.api.Test

/** 오류 코드 → HTTP 상태 표 (CLAUDE.md §5-1) */
class DeliveryExceptionHandlerTest {
    private val handler = DeliveryExceptionHandler()

    @Test
    fun `도메인 예외는 오류 코드에 맞는 상태와 code 로 답한다`() {
        handler.domain(InvalidIdentifierException("커밋 SHA 형식이 아닙니다 (길이 3)")).let {
            it.status shouldBe 400
            it.properties!!["code"] shouldBe "INVALID_IDENTIFIER"
            it.detail shouldBe "커밋 SHA 형식이 아닙니다 (길이 3)"
        }
        handler.domain(DeliveryNotFoundException()).let {
            it.status shouldBe 404
            it.properties!!["code"] shouldBe "DELIVERY_NOT_FOUND"
        }
        handler.domain(ConcurrentUpdateException()).let {
            it.status shouldBe 409
            it.properties!!["code"] shouldBe "CONCURRENT_UPDATE"
        }
    }
}
