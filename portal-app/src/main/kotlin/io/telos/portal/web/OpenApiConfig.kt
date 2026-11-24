package io.telos.portal.web

import io.swagger.v3.oas.models.Components
import io.swagger.v3.oas.models.OpenAPI
import io.swagger.v3.oas.models.info.Info
import io.swagger.v3.oas.models.security.SecurityRequirement
import io.swagger.v3.oas.models.security.SecurityScheme
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

/**
 * API 문서 정보 (springdoc, springdoc.api-docs.enabled 일 때만). FE 타입 생성의 원본이다 (ADR 0018, CLAUDE.md §6).
 * 인증은 BFF 세션 쿠키다. 상태를 바꾸는 요청은 XSRF-TOKEN 쿠키 값을 X-XSRF-TOKEN 헤더로 보낸다.
 * 오류는 모두 application/problem+json 이다 (ADR 0023, CLAUDE.md §5-1)
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(prefix = "springdoc.api-docs", name = ["enabled"], havingValue = "true")
class OpenApiConfig {
    @Bean
    fun portalOpenApi(): OpenAPI =
        OpenAPI()
            .info(
                Info()
                    .title("Telos Portal API")
                    .version("v1")
                    .description(
                        "포털 사용자 API. 인증은 BFF 세션 쿠키(TELOS_SESSION), 상태를 바꾸는 요청은 X-XSRF-TOKEN 헤더가 필요하다. " +
                            "오류는 RFC 9457 application/problem+json 이고 code·traceId 를 담는다. 목록은 {items, nextCursor} 다.",
                    ),
            ).components(Components().addSecuritySchemes(SESSION, sessionCookie()))
            .addSecurityItem(SecurityRequirement().addList(SESSION))

    private fun sessionCookie(): SecurityScheme =
        SecurityScheme()
            .type(SecurityScheme.Type.APIKEY)
            .`in`(SecurityScheme.In.COOKIE)
            .name(COOKIE)

    private companion object {
        const val SESSION = "session"
        const val COOKIE = "TELOS_SESSION"
    }
}
