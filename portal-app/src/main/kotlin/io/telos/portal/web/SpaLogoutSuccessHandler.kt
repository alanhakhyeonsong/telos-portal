package io.telos.portal.web

import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.http.MediaType
import org.springframework.security.core.Authentication
import org.springframework.security.oauth2.client.oidc.web.logout.OidcClientInitiatedLogoutSuccessHandler
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository
import tools.jackson.databind.json.JsonMapper

/**
 * 로그아웃 뒤 이동 (5-5 P6). FE 는 fetch 로 POST /logout 을 부르는데, fetch 는 교차 출처(Keycloak end-session) 302 를 따라가거나 읽지 못한다.
 * Accept 가 JSON 이면 200 과 {"redirectUrl": "<Keycloak end-session 주소>"} 를 주고 FE 가 브라우저를 옮긴다. 그 밖은 지금처럼 302 다.
 * 주소에는 id_token_hint 가 들어간다(Keycloak 이 요구하는 값, 세션 끝과 함께 쓸모가 없어진다). 응답은 로그·감사 기록에 남기지 않는다
 */
class SpaLogoutSuccessHandler(
    clients: ClientRegistrationRepository,
) : OidcClientInitiatedLogoutSuccessHandler(clients) {
    override fun onLogoutSuccess(
        request: HttpServletRequest,
        response: HttpServletResponse,
        authentication: Authentication?,
    ) {
        val accept = request.getHeader("Accept").orEmpty()
        if (!accept.contains(MediaType.APPLICATION_JSON_VALUE)) {
            super.onLogoutSuccess(request, response, authentication)
            return
        }
        val target = determineTargetUrl(request, response, authentication)
        response.status = HttpServletResponse.SC_OK
        response.contentType = MediaType.APPLICATION_JSON_VALUE
        response.setHeader("Cache-Control", "no-store")
        response.writer.write(json.writeValueAsString(mapOf("redirectUrl" to target)))
    }

    private companion object {
        val json: JsonMapper = JsonMapper.builder().build()
    }
}
