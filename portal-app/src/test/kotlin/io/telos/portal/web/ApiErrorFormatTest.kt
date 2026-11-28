package io.telos.portal.web

import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldMatch
import io.kotest.matchers.string.shouldNotContain
import io.telos.portal.TestPostgres
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.system.CapturedOutput
import org.springframework.boot.test.system.OutputCaptureExtension
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Import
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.oidcLogin
import org.springframework.test.context.ActiveProfiles
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.ResultActionsDsl
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.post
import tools.jackson.databind.json.JsonMapper

/**
 * 오류 응답 형식 회귀 (CLAUDE.md §5-1, ADR 0023): 보안 필터·MVC·도메인 모듈 어디서 나든 problem+json 하나이고,
 * code·traceId 가 있으며 traceId 는 응답 헤더 X-Trace-Id 와 같다
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestPostgres::class)
@ExtendWith(OutputCaptureExtension::class)
class ApiErrorFormatTest {
    @Autowired
    lateinit var mvc: MockMvc

    private val json = JsonMapper()

    private val dev =
        oidcLogin().idToken { it.subject("sub-dev").claim("preferred_username", "dev").claim("groups", listOf("tenant-team-a")) }

    private fun ResultActionsDsl.problem(
        status: Int,
        code: String,
        instance: String,
    ) {
        val res = andReturn().response
        res.status shouldBe status
        res.contentType shouldBe "application/problem+json"
        val body = json.readTree(res.contentAsString)
        body.get("status").asInt() shouldBe status
        body.get("code").asString() shouldBe code
        body.get("instance").asString() shouldBe instance
        body.get("title").asString().isNotBlank() shouldBe true
        body.get("detail").asString().isNotBlank() shouldBe true
        val traceId = body.get("traceId").asString()
        traceId shouldMatch Regex("^[0-9a-f]{32}$")
        res.getHeader("X-Trace-Id") shouldBe traceId
    }

    @Test
    fun `미인증 API 는 401 UNAUTHENTICATED`() {
        mvc.get("/api/me").problem(401, "UNAUTHENTICATED", "/api/me")
    }

    @Test
    fun `CSRF 토큰이 없으면 403 CSRF_INVALID`() {
        mvc.post("/logout") { with(dev) }.problem(403, "CSRF_INVALID", "/logout")
    }

    @Test
    fun `포털 API 밖 경로는 403 ACCESS_DENIED`() {
        mvc.get("/actuator/env") { with(dev) }.problem(403, "ACCESS_DENIED", "/actuator/env")
    }

    @Test
    fun `없는 API 경로는 404 NOT_FOUND, 틀린 메서드는 405 METHOD_NOT_ALLOWED`() {
        mvc.get("/api/nope") { with(dev) }.problem(404, "NOT_FOUND", "/api/nope")
        mvc.post("/api/me", dsl = mvc.xsrf(dev)).problem(405, "METHOD_NOT_ALLOWED", "/api/me")
    }

    @Test
    fun `도메인 모듈 오류는 모듈 오류 코드로 400`() {
        mvc
            .get("/api/me/permissions") {
                with(dev)
                param("resource", "arn:aws:s3:::bucket")
            }.problem(400, "INVALID_RESOURCE", "/api/me/permissions")
    }

    @Test
    fun `다른 팀 리소스는 404 NOT_FOUND, 식별자 형식 오류는 400 INVALID_IDENTIFIER`() {
        mvc.get("$DELIVERIES_B") { with(dev) }.problem(404, "NOT_FOUND", DELIVERIES_B)
        mvc.get("$DELIVERIES_A/xyz") { with(dev) }.problem(400, "INVALID_IDENTIFIER", "$DELIVERIES_A/xyz")
    }

    @Test
    fun `논리 환경 대응표에 없는 환경은 404 ENVIRONMENT_NOT_FOUND (ADR 0031)`() {
        val path = "/api/teams/team-a/apps/web/environments/alpha-kr1/deliveries"
        mvc.get(path) { with(dev) }.problem(404, "ENVIRONMENT_NOT_FOUND", path)
    }

    @Test
    fun `목록 limit 범위 밖과 깨진 cursor 는 400 INVALID_PAGE_REQUEST`() {
        mvc
            .get(DELIVERIES_A) {
                with(dev)
                param("limit", "101")
            }.problem(400, "INVALID_PAGE_REQUEST", DELIVERIES_A)
        mvc
            .get(DELIVERIES_A) {
                with(dev)
                param("cursor", "!!")
            }.problem(400, "INVALID_PAGE_REQUEST", DELIVERIES_A)
    }

    @Test
    fun `보안 거부는 응답과 같은 추적 ID 로 INFO 로그 한 줄을 남긴다, 쿼리 값은 남기지 않는다`(output: CapturedOutput) {
        val res = mvc.get("/api/me?token=secret-value").andReturn().response
        val traceId = res.getHeader("X-Trace-Id")!!
        val lines = output.out.lines().filter { it.contains("보안 거부") && it.contains(traceId) }
        lines.size shouldBe 1
        lines[0] shouldContain "status=401 code=UNAUTHENTICATED method=GET path=/api/me"
        lines[0] shouldNotContain "secret-value"
    }

    @Test
    fun `성공 응답에도 추적 ID 헤더가 있다`() {
        mvc
            .get("/api/me") { with(dev) }
            .andReturn()
            .response
            .getHeader("X-Trace-Id")!! shouldMatch Regex("^[0-9a-f]{32}$")
    }

    private companion object {
        const val DELIVERIES_A = "/api/teams/team-a/apps/web/environments/alpha/deliveries"
        const val DELIVERIES_B = "/api/teams/team-b/apps/web/environments/alpha/deliveries"
    }
}
