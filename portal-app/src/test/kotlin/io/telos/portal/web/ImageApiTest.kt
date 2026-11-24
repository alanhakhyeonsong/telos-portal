package io.telos.portal.web

import io.telos.portal.TestPostgres
import io.telos.portal.delivery.application.port.inbound.app.AppKey
import io.telos.portal.delivery.application.port.inbound.image.ImageInPort
import io.telos.portal.delivery.application.port.inbound.image.ImagePageResult
import io.telos.portal.delivery.application.port.outbound.registry.RegistryImage
import io.telos.portal.delivery.domain.model.ImageDigest
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.oidcLogin
import org.springframework.test.context.ActiveProfiles
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.get

/** 앱 상세 > 이미지 API (5-5 P5c). 레지스트리 포트는 가짜, 인가는 실제 정책 (team-a viewer 는 image:Read, team-b 는 다른 팀) */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestPostgres::class, ImageApiTest.Images::class)
class ImageApiTest {
    @Autowired
    lateinit var mvc: MockMvc

    @TestConfiguration(proxyBeanMethods = false)
    class Images {
        @Bean
        fun fakeImages(): ImageInPort =
            object : ImageInPort {
                override fun list(
                    app: AppKey,
                    limit: Int,
                    page: Int,
                ) = ImagePageResult(
                    listOf(RegistryImage(ImageDigest("sha256:" + "a".repeat(64)), listOf("main-1-abc"), null, 10, true, true, null)),
                    if (page == 1) 2 else null,
                )
            }
    }

    private fun user(
        name: String,
        vararg groups: String,
    ) = oidcLogin().idToken { it.subject("sub-$name").claim("preferred_username", name).claim("groups", groups.toList()) }

    @Test
    fun `팀 viewer 는 이미지를 보고, 다음 쪽 커서로 이어지며, 다른 팀은 404 다`() {
        val viewer = user("viewer-a", "tenant-team-a")
        val first =
            mvc
                .get("/api/teams/team-a/apps/web/images") {
                    with(viewer)
                    param("limit", "5")
                }.andExpect {
                    status { isOk() }
                    jsonPath("$.items[0].signed") { value(true) }
                    jsonPath("$.items[0].sbom") { value(true) }
                    jsonPath("$.items[0].vulnerabilities") { value(null) }
                }.andReturn()
        val cursor = Regex("\"nextCursor\":\"([^\"]+)\"").find(first.response.contentAsString)!!.groupValues[1]
        mvc
            .get("/api/teams/team-a/apps/web/images") {
                with(viewer)
                param("cursor", cursor)
            }.andExpect { jsonPath("$.nextCursor") { value(null) } }
        mvc.get("/api/teams/team-a/apps/web/images") { with(user("outsider", "tenant-team-b")) }.andExpect {
            status { isNotFound() }
            jsonPath("$.code") { value("NOT_FOUND") }
        }
    }
}
