package io.telos.portal.web

import io.kotest.matchers.collections.shouldContainAll
import io.kotest.matchers.collections.shouldNotContain
import io.kotest.matchers.shouldBe
import io.telos.portal.TestPostgres
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Import
import org.springframework.http.MediaType
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.oidcLogin
import org.springframework.test.context.ActiveProfiles
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.get
import tools.jackson.databind.json.JsonMapper
import java.io.File

/** API 문서 (springdoc): 켜면 로그인한 사용자에게 /api 경로만 싣고, 미인증은 401 이다. 문서는 build/openapi/portal-api.json 에도 남긴다(FE 타입 원본) */
@SpringBootTest(properties = ["springdoc.api-docs.enabled=true", "springdoc.swagger-ui.enabled=true"])
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestPostgres::class)
class OpenApiDocTest {
    @Autowired
    lateinit var mvc: MockMvc

    private val dev =
        oidcLogin().idToken {
            it
                .subject(
                    "sub-dev",
                ).claim("preferred_username", "dev")
                .claim("groups", listOf("tenant-team-a"))
        }

    @Test
    fun `문서는 사용자 API 경로만 싣는다`() {
        val body =
            mvc
                .get("/v3/api-docs") { with(dev) }
                .andExpect { status { isOk() } }
                .andReturn()
                .response.contentAsString
        val doc = JsonMapper().readTree(body)
        doc.get("info").get("title").asString() shouldBe "Telos Portal API"
        val paths = doc.get("paths").propertyNames().toList()
        paths shouldContainAll listOf("/api/me", "/api/apps", "/api/teams/{team}/apps/{app}/builds", "/api/teams/{team}/apps/{app}/images")
        paths.none { it.startsWith("/hooks") || it.startsWith("/internal") } shouldBe true
        paths shouldNotContain "/error"
        // FE 타입 생성 원본 (frontend 의 npm run api:sync 가 읽는다). 빌드 산출물이라 커밋하지 않는다
        File("build/openapi").mkdirs()
        File("build/openapi/portal-api.json").writeText(JsonMapper().writerWithDefaultPrettyPrinter().writeValueAsString(doc) + "\n")
    }

    @Test
    fun `Swagger UI 는 로그인한 사용자만, 미인증 브라우저는 로그인으로 보내고 그 밖은 401 이다`() {
        mvc.get("/swagger-ui/index.html") { with(dev) }.andExpect { status { isOk() } }
        mvc.get("/swagger-ui/index.html") { accept = MediaType.TEXT_HTML }.andExpect { status { is3xxRedirection() } }
        mvc.get("/v3/api-docs").andExpect { status { isUnauthorized() } }
    }
}
