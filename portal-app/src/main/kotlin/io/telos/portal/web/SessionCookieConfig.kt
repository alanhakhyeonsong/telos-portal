package io.telos.portal.web

import org.springframework.beans.factory.annotation.Value
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.session.web.http.CookieSerializer
import org.springframework.session.web.http.DefaultCookieSerializer

/**
 * BFF 세션 쿠키 (design.md §3.11.5). Spring Boot 4.1 은 server.servlet.session.cookie.* 를 Spring Session 쿠키에
 * 적용하지 않아(2026-11-24 실측: 이름 SESSION, HttpOnly·SameSite 없음) 직렬화기를 직접 둔다. 값은 같은 속성에서 읽는다
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnClass(DefaultCookieSerializer::class)
class SessionCookieConfig {
    @Bean
    fun cookieSerializer(
        @Value("\${server.servlet.session.cookie.name:TELOS_SESSION}") name: String,
        @Value("\${server.servlet.session.cookie.secure:true}") secure: Boolean,
        @Value("\${server.servlet.session.cookie.same-site:Lax}") sameSite: String,
    ): CookieSerializer =
        DefaultCookieSerializer().apply {
            setCookieName(name)
            setUseHttpOnlyCookie(true)
            setUseSecureCookie(secure)
            setSameSite(sameSite.replaceFirstChar { it.uppercase() })
            setCookiePath("/")
        }
}
