package io.telos.portal.web

import jakarta.servlet.http.Cookie
import org.springframework.test.web.servlet.MockHttpServletRequestDsl
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.request.RequestPostProcessor

/**
 * 화면(SPA)과 같은 방법으로 CSRF 토큰을 붙인다: GET 응답의 XSRF-TOKEN 쿠키를 받아 쿠키와 X-XSRF-TOKEN 헤더로 돌려보낸다.
 * spring-security-test 의 csrf() 는 쓰지 않는다. 공유 CsrfFilter 의 저장소를 시험용으로 바꿔 두어,
 * 같은 컨텍스트의 뒤 시험에서 XSRF-TOKEN 쿠키가 써지지 않는다(2026-11-24 확인)
 */
fun MockMvc.xsrf(login: RequestPostProcessor): MockHttpServletRequestDsl.() -> Unit {
    val token =
        get("/api/me") { with(login) }
            .andReturn()
            .response
            .getCookie(XSRF_COOKIE)!!
            .value
    return {
        with(login)
        cookie(Cookie(XSRF_COOKIE, token))
        header(XSRF_HEADER, token)
    }
}

private const val XSRF_COOKIE = "XSRF-TOKEN"
private const val XSRF_HEADER = "X-XSRF-TOKEN"
