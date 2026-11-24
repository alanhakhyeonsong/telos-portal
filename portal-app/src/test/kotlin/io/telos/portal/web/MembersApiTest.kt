package io.telos.portal.web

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

/** 구성원 조회 (5-5 P6, iam:Read). 인가는 실제 정책(시험용 iam/): team-a 그룹은 viewer, 운영자는 팀 권한이 없다 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestPostgres::class)
class MembersApiTest {
    @Autowired
    lateinit var mvc: MockMvc

    private fun user(
        name: String,
        vararg groups: String,
    ) = oidcLogin().idToken { it.subject("sub-$name").claim("preferred_username", name).claim("groups", groups.toList()) }

    @Test
    fun `팀 구성원은 바인딩을 역할 순으로 본다`() {
        mvc.get("/api/teams/team-a/members") { with(user("someone", "tenant-team-a")) }.andExpect {
            status { isOk() }
            jsonPath("$.team") { value("team-a") }
            jsonPath("$.teamGroup") { value("tenant-team-a") }
            jsonPath("$.members[0].name") { value("admin") }
            jsonPath("$.members[0].kind") { value("USER") }
            jsonPath("$.members[0].roles[0]") { value("team-admin") }
            jsonPath("$.members[3].kind") { value("GROUP") }
            jsonPath("$.roles[0].name") { value("team-admin") }
            jsonPath("$.policyRevision") { isNotEmpty() }
        }
    }

    @Test
    fun `다른 팀은 404, 팀 권한이 없는 운영자는 403, 잘못된 팀 이름은 400, 미인증은 401`() {
        mvc.get("/api/teams/team-b/members") { with(user("someone", "tenant-team-a")) }.andExpect {
            status { isNotFound() }
            jsonPath("$.code") { value("NOT_FOUND") }
        }
        mvc.get("/api/teams/team-a/members") { with(user("op", "telos-operators")) }.andExpect {
            status { isForbidden() }
            jsonPath("$.code") { value("ACCESS_DENIED") }
        }
        mvc.get("/api/teams/Team_A/members") { with(user("someone", "tenant-team-a")) }.andExpect { status { isBadRequest() } }
        mvc.get("/api/teams/team-a/members").andExpect { status { isUnauthorized() } }
    }
}
