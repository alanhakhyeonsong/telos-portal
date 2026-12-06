package io.telos.portal.web

import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldEndWith
import io.telos.portal.TestPostgres
import io.telos.portal.delivery.application.port.inbound.rollback.RollbackCommand
import io.telos.portal.delivery.application.port.inbound.rollback.RollbackInPort
import io.telos.portal.delivery.application.port.inbound.rollback.RollbackMode
import io.telos.portal.delivery.application.port.inbound.rollback.RollbackResult
import io.telos.portal.delivery.domain.exception.NoRollbackTargetException
import io.telos.portal.delivery.domain.model.CommitSha
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import org.springframework.http.MediaType
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.oidcLogin
import org.springframework.test.context.ActiveProfiles
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.post

/**
 * 롤백 API (5-5 P5e). 롤백 포트는 가짜, 인가는 실제 정책(시험용 iam/):
 * developer(dev) 는 Alpha·Beta 롤백, Prod 는 release-manager(rm), team-a 그룹 viewer 는 롤백 없음, team-b 는 다른 팀
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestPostgres::class, RollbackApiTest.Ports::class)
class RollbackApiTest {
    @Autowired
    lateinit var mvc: MockMvc

    @Autowired
    lateinit var received: MutableList<RollbackCommand>

    @TestConfiguration(proxyBeanMethods = false)
    class Ports {
        @Bean
        fun receivedRollbacks(): MutableList<RollbackCommand> = mutableListOf()

        @Bean
        fun fakeRollback(received: MutableList<RollbackCommand>): RollbackInPort =
            object : RollbackInPort {
                override fun rollback(command: RollbackCommand): RollbackResult {
                    received += command
                    if (command.scope.app.value == "none") throw NoRollbackTargetException("되돌릴 이전 배포가 없습니다")
                    return RollbackResult(CommitSha("1".repeat(40)), null, RollbackMode.COMMIT, CommitSha("f".repeat(40)), null)
                }
            }
    }

    private fun user(
        name: String,
        vararg groups: String,
    ) = oidcLogin().idToken { it.subject("sub-$name").claim("preferred_username", name).claim("groups", groups.toList()) }

    private fun path(
        env: String,
        app: String = "web",
        team: String = "team-a",
    ) = "/api/teams/$team/apps/$app/environments/$env/rollback"

    @Test
    fun `developer 는 Alpha 롤백이 202 와 대상 배포 기록 주소이고, 요청 ID 와 사용자 이름을 넘긴다`() {
        val dev = user("dev", "tenant-team-a")
        val res =
            mvc
                .post(path("alpha"), dsl = mvc.xsrf(dev))
                .andReturn()
                .response
        res.status shouldBe 202
        res.getHeader("Location")!! shouldEndWith "/api/teams/team-a/apps/web/environments/alpha/deliveries/${"1".repeat(40)}"
        val command = received.last()
        command.requestedBy shouldBe "dev"
        command.requestId shouldBe res.getHeader("X-Trace-Id")
        command.target shouldBe null
    }

    @Test
    fun `developer 의 Prod 롤백과 viewer 의 롤백은 403, 다른 팀은 404, CSRF 없으면 403 이다`() {
        val dev = user("dev", "tenant-team-a")
        mvc.post(path("prod"), dsl = mvc.xsrf(dev)).andExpect { jsonPath("$.code") { value("ACCESS_DENIED") } }
        mvc
            .post(
                path("alpha"),
                dsl = mvc.xsrf(user("viewer-a", "tenant-team-a")),
            ).andExpect { jsonPath("$.code") { value("ACCESS_DENIED") } }
        mvc.post(path("alpha"), dsl = mvc.xsrf(user("outsider", "tenant-team-b"))).andExpect { jsonPath("$.code") { value("NOT_FOUND") } }
        mvc.post(path("alpha")) { with(dev) }.andExpect { jsonPath("$.code") { value("CSRF_INVALID") } }
    }

    @Test
    fun `release-manager 는 Prod 롤백을 대상 커밋 지정으로 한다, 되돌릴 배포가 없으면 409 다`() {
        val rm = user("rm", "tenant-team-a")
        val xsrf = mvc.xsrf(rm)
        mvc
            .post(path("prod")) {
                xsrf()
                contentType = MediaType.APPLICATION_JSON
                content = """{"targetCommitSha":"${"1".repeat(40)}"}"""
            }.andExpect { status { isAccepted() } }
        received.last().target shouldBe CommitSha("1".repeat(40))
        mvc.post(path("alpha", app = "none"), dsl = mvc.xsrf(user("dev", "tenant-team-a"))).andExpect {
            status { isConflict() }
            jsonPath("$.code") { value("NO_ROLLBACK_TARGET") }
        }
        mvc
            .post(path("prod")) {
                xsrf()
                contentType = MediaType.APPLICATION_JSON
                content = """{"targetCommitSha":"nope"}"""
            }.andExpect { jsonPath("$.code") { value("INVALID_IDENTIFIER") } }
    }

    @Test
    fun `대상 빌드 번호는 커밋과 함께만 받는다 (FX-D1)`() {
        val rm = user("rm", "tenant-team-a")
        val xsrf = mvc.xsrf(rm)
        mvc
            .post(path("prod")) {
                xsrf()
                contentType = MediaType.APPLICATION_JSON
                content = """{"targetCommitSha":"${"1".repeat(40)}","targetBuildNumber":16}"""
            }.andExpect { status { isAccepted() } }
        received.last().targetBuildNumber shouldBe 16L
        listOf("""{"targetBuildNumber":16}""", """{"targetCommitSha":"${"1".repeat(40)}","targetBuildNumber":0}""").forEach { body ->
            mvc
                .post(path("prod")) {
                    xsrf()
                    contentType = MediaType.APPLICATION_JSON
                    content = body
                }.andExpect {
                    status { isBadRequest() }
                    jsonPath("$.code") { value("INVALID_IDENTIFIER") }
                }
        }
    }
}
