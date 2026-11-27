package io.telos.portal.web

import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.collections.shouldNotContain
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldMatch
import io.telos.portal.TestPostgres
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Import
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.oidcLogin
import org.springframework.test.context.ActiveProfiles
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.get
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper

/** GET /api/me/permissions (design.md §3.13.5, 5-5 P3). 정책은 시험용 iam/ (team-a 바인딩) */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestPostgres::class)
class PermissionsApiTest {
    @Autowired
    lateinit var mvc: MockMvc

    private val json = JsonMapper()

    private fun user(
        name: String,
        vararg groups: String,
    ) = oidcLogin().idToken { it.subject("sub-$name").claim("preferred_username", name).claim("groups", groups.toList()) }

    private fun permissions(
        login: org.springframework.test.web.servlet.request.RequestPostProcessor,
        vararg resources: String,
    ): Pair<JsonNode, String?> {
        val res =
            mvc
                .get("/api/me/permissions") {
                    with(login)
                    resources.forEach { param("resource", it) }
                }.andExpect { status { isOk() } }
                .andReturn()
                .response
        return json.readTree(res.contentAsString) to res.getHeader("X-Telos-Policy-Revision")
    }

    private fun JsonNode.res(i: Int) = get("resources").get(i)

    private fun JsonNode.strings(field: String): List<String> = get(field).let { n -> (0 until n.size()).map { n.get(it).asString() } }

    @Test
    fun `developer 는 Alpha 롤백이 되고 Prod 롤백은 안 되며, 다른 팀 리소스는 허용이 없다`() {
        val (body, revision) =
            permissions(
                user("dev", "tenant-team-a"),
                "trn:telos:alpha:team-a:app/web",
                "trn:telos:prod:team-a:app/web",
                "trn:telos:alpha:team-b:app/web",
            )
        revision!! shouldMatch Regex("^[0-9a-f]{12}$")
        body.get("policyRevision").asString() shouldBe revision
        body.get("ttlSeconds").asInt() shouldBe 60
        body.res(0).strings("allowed") shouldContain "deploy:Rollback"
        body.res(0).strings("allowed") shouldContain "runtime:ReadLogs"
        body.res(1).strings("denied") shouldContain "deploy:Rollback"
        body.res(2).strings("allowed") shouldBe emptyList()
        body.get("products").get("build").asBoolean() shouldBe true
        body.get("products").get("platform").asBoolean() shouldBe false
    }

    @Test
    fun `viewer 는 조회만, 로그는 별도 권한이라 안 된다`() {
        val (body, _) = permissions(user("someone", "tenant-team-a"), "trn:telos:alpha:team-a:app/web")
        body.res(0).strings("allowed") shouldContain "deploy:Read"
        body.res(0).strings("allowed") shouldNotContain "runtime:ReadLogs"
        body.res(0).strings("allowed") shouldNotContain "build:Run"
    }

    @Test
    fun `운영자는 플랫폼 메뉴만 켜진다`() {
        val (body, _) = permissions(user("op", "telos-operators"), "trn:telos:mgmt:*:platform/tenants")
        body.get("products").get("platform").asBoolean() shouldBe true
        body.get("products").get("deploy").asBoolean() shouldBe false
        body.res(0).strings("allowed") shouldContain "platform:Reconcile"
        body.res(0).strings("allowed") shouldContain "platform:RegisterTenant"
    }

    @Test
    fun `잘못된 TRN 과 너무 많은 리소스는 400`() {
        mvc
            .get("/api/me/permissions") {
                with(user("dev", "tenant-team-a"))
                param("resource", "arn:aws:s3:::bucket")
            }.andExpect {
                status { isBadRequest() }
                jsonPath("$.code") { value("INVALID_RESOURCE") }
            }
        mvc
            .get("/api/me/permissions") {
                with(user("dev", "tenant-team-a"))
                (1..51).forEach { param("resource", "trn:telos:alpha:team-a:app/a$it") }
            }.andExpect { status { isBadRequest() } }
    }

    @Test
    fun `리소스가 없으면 제품 요약만`() {
        val (body, _) = permissions(user("dev", "tenant-team-a"))
        body.get("resources").size() shouldBe 0
        body.strings("teams") shouldBe listOf("team-a")
    }
}
