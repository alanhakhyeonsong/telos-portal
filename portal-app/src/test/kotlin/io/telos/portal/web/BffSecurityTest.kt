package io.telos.portal.web

import io.kotest.matchers.collections.shouldContainAll
import io.kotest.matchers.ints.shouldBeGreaterThan
import io.kotest.matchers.shouldNotBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import io.telos.portal.TestPostgres
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Import
import org.springframework.http.MediaType
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.oidcLogin
import org.springframework.test.context.ActiveProfiles
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.post

/** BFF 보안 규칙 (design.md §3.11.5, 5-5 P2). 실제 Keycloak 왕복은 make portal-dev 와 브라우저로 확인한다 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestPostgres::class)
class BffSecurityTest {
    @Autowired
    lateinit var mvc: MockMvc

    @Autowired
    lateinit var jdbc: JdbcTemplate

    private fun developer(vararg groups: String) =
        oidcLogin().idToken {
            it.subject("sub-dev1").claim("preferred_username", "dev1").claim("groups", groups.toList())
        }

    @Test
    fun `미인증 API 는 로그인 페이지로 보내지 않고 401`() {
        mvc.get("/api/me").andExpect { status { isUnauthorized() } }
    }

    @Test
    fun `로그인 시작은 Keycloak 으로 PKCE S256 과 함께 보내고 세션 쿠키는 HttpOnly·SameSite=Lax`() {
        val before = jdbc.queryForObject("select count(*) from spring_session", Int::class.java)!!
        val res =
            mvc
                .get("/oauth2/authorization/keycloak")
                .andExpect { status { is3xxRedirection() } }
                .andReturn()
                .response
        val location = res.getHeader("Location")!!
        location shouldContain "https://sso.example.test/realms/telos/protocol/openid-connect/auth"
        location shouldContain "code_challenge="
        location shouldContain "code_challenge_method=S256"
        location shouldContain "scope=openid%20profile%20email%20groups"
        val cookie = res.getHeaders("Set-Cookie").first { it.startsWith("TELOS_SESSION=") }
        cookie shouldContain "HttpOnly"
        cookie shouldContain "SameSite=Lax"
        // 인가 요청 상태는 서버 세션(PostgreSQL)에 있다
        jdbc.queryForObject("select count(*) from spring_session", Int::class.java)!! shouldBeGreaterThan before
    }

    @Test
    fun `로그인한 사용자의 팀과 플랫폼 역할`() {
        val body =
            mvc
                .get("/api/me") { with(developer("tenant-team-sample", "telos-viewers", "telos-portal-ci-run")) }
                .andExpect { status { isOk() } }
                .andReturn()
                .response.contentAsString
        body shouldContain "\"username\":\"dev1\""
        body shouldContain "\"teams\":[\"team-sample\"]"
        body shouldContain "\"platformRoles\":[\"VIEWER\"]"
        // 응답에 토큰을 싣지 않는다
        body shouldNotContain "token"
    }

    @Test
    fun `상태를 바꾸는 요청은 CSRF 토큰이 없으면 403`() {
        mvc.post("/logout") { with(developer("tenant-team-sample")) }.andExpect { status { isForbidden() } }
        mvc.post("/logout", dsl = mvc.xsrf(developer("tenant-team-sample"))).andExpect { status { is3xxRedirection() } }
    }

    @Test
    fun `FE 로그아웃(Accept JSON)은 302 대신 200 과 이동할 주소다`() {
        val csrf = mvc.xsrf(developer("tenant-team-sample"))
        mvc
            .post("/logout") {
                csrf()
                accept = MediaType.APPLICATION_JSON
            }.andExpect {
                status { isOk() }
                header { string("Cache-Control", "no-store") }
                jsonPath("$.redirectUrl") { isNotEmpty() }
            }
    }

    @Test
    fun `프로브는 인증 없이 상태만 주고, 액추에이터 경로는 막는다`() {
        mvc.get("/healthz").andExpect {
            status { isOk() }
            jsonPath("$.status") { value("UP") }
            jsonPath("$.components") { doesNotExist() }
        }
        mvc.get("/readyz").andExpect {
            status { isOk() }
            jsonPath("$.status") { value("UP") }
        }
        mvc.get("/actuator/health").andExpect { status { isUnauthorized() } }
        mvc.get("/actuator/health") { with(developer("tenant-team-sample")) }.andExpect { status { isForbidden() } }
    }

    @Test
    fun `포털 API 와 로그인 경로 밖은 로그인해도 거부`() {
        mvc.get("/actuator/env") { with(developer("tenant-team-sample")) }.andExpect { status { isForbidden() } }
        mvc.post("/internal/provisioner/all", dsl = mvc.xsrf(developer("tenant-team-sample"))).andExpect { status { isForbidden() } }
    }

    @Test
    fun `SPA 용 CSRF 쿠키는 스크립트가 읽을 수 있고 세션 쿠키와 다르다`() {
        val res = mvc.get("/api/me") { with(developer("tenant-team-sample")) }.andReturn().response
        val all = res.getHeaders("Set-Cookie")
        val xsrf = all.firstOrNull { it.startsWith("XSRF-TOKEN=") }
        xsrf shouldNotBe null
        xsrf!! shouldNotContain "HttpOnly"
        all.map { it.substringBefore('=') }.toSet() shouldContainAll listOf("XSRF-TOKEN")
    }
}
