package io.telos.portal.web

import io.kotest.matchers.shouldBe
import jakarta.servlet.RequestDispatcher
import org.junit.jupiter.api.Test
import org.springframework.mock.web.MockHttpServletRequest

/** 컨테이너 오류 디스패치(/error)도 problem+json 이다. MockMvc 는 오류 디스패치를 하지 않아 직접 부른다 */
class PortalErrorControllerTest {
    private val controller = PortalErrorController()

    private fun request(
        status: Int,
        exception: Throwable? = null,
    ) = MockHttpServletRequest("GET", "/error").apply {
        setAttribute(RequestDispatcher.ERROR_STATUS_CODE, status)
        setAttribute(RequestDispatcher.ERROR_REQUEST_URI, "/api//me")
        exception?.let { setAttribute(RequestDispatcher.ERROR_EXCEPTION, it) }
    }

    @Test
    fun `방화벽 거부 400 은 BAD_REQUEST`() {
        val p = controller.error(request(400))
        p.status shouldBe 400
        p.properties!!["code"] shouldBe "BAD_REQUEST"
        p.instance.toString() shouldBe "/api//me"
    }

    @Test
    fun `필터 예외 500 은 INTERNAL_ERROR 이고 원문을 내보내지 않는다`() {
        val p = controller.error(request(500, IllegalStateException("jdbc:postgresql://db password=x")))
        p.status shouldBe 500
        p.properties!!["code"] shouldBe "INTERNAL_ERROR"
        p.detail shouldBe "요청을 처리하지 못했습니다"
    }
}
