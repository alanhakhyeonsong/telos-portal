package io.telos.portal.web

import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldEndWith
import io.telos.portal.TestPostgres
import io.telos.portal.delivery.application.port.inbound.connect.ConnectAppInPort
import io.telos.portal.delivery.application.port.inbound.connect.ConnectCommand
import io.telos.portal.delivery.application.port.inbound.connect.ConnectResult
import io.telos.portal.delivery.application.port.inbound.connect.ConnectionState
import io.telos.portal.delivery.application.port.inbound.connect.ConnectionStatus
import io.telos.portal.delivery.domain.exception.AppAlreadyConnectedException
import io.telos.portal.delivery.domain.model.AppName
import io.telos.portal.delivery.domain.model.EnvironmentId
import io.telos.portal.delivery.domain.model.GitRepository
import io.telos.portal.delivery.domain.model.TenantId
import io.telos.portal.delivery.domain.model.WorkloadType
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
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.post

/**
 * 저장소 연결 API (5-5 P5f). 연결 포트는 가짜, 인가는 실제 정책(시험용 iam/):
 * team-admin(admin) 만 연결 요청, 상태는 repo:Read(viewer 포함), team-b 는 다른 팀
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestPostgres::class, ConnectApiTest.Ports::class)
class ConnectApiTest {
    @Autowired
    lateinit var mvc: MockMvc

    @Autowired
    lateinit var received: MutableList<ConnectCommand>

    @TestConfiguration(proxyBeanMethods = false)
    class Ports {
        @Bean
        fun receivedConnects(): MutableList<ConnectCommand> = mutableListOf()

        @Bean
        fun fakeConnect(received: MutableList<ConnectCommand>): ConnectAppInPort =
            object : ConnectAppInPort {
                override fun connect(command: ConnectCommand): ConnectResult {
                    received += command
                    if (command.app.value == "dup") throw AppAlreadyConnectedException()
                    return ConnectResult(command.app, "telos/connect/${command.app}", "https://github.com/o/r/pull/1")
                }

                override fun connection(
                    tenant: TenantId,
                    app: AppName,
                ) = ConnectionStatus(
                    app,
                    ConnectionState.WAITING_RECONCILE,
                    "https://github.com/o/r/pull/1",
                    listOf(EnvironmentId("alpha")),
                    false,
                )
            }
    }

    private fun user(
        name: String,
        vararg groups: String,
    ) = oidcLogin().idToken { it.subject("sub-$name").claim("preferred_username", name).claim("groups", groups.toList()) }

    private val body =
        """{"app":"web","sourceRepository":"https://github.com/o/web-src.git","environments":["alpha"],"workloadType":"WORKER"}"""

    @Test
    fun `team-admin 은 연결 요청이 202 와 연결 상태 주소이고, 요청 값을 해석해 넘긴다`() {
        val admin = user("admin", "tenant-team-a")
        val xsrf = mvc.xsrf(admin)
        val res =
            mvc
                .post("/api/teams/team-a/apps") {
                    xsrf()
                    contentType = MediaType.APPLICATION_JSON
                    content = body
                }.andReturn()
                .response
        res.status shouldBe 202
        res.getHeader("Location")!! shouldEndWith "/api/teams/team-a/apps/web/connection"
        val command = received.last()
        command.source shouldBe GitRepository("o", "web-src")
        command.workload shouldBe WorkloadType.WORKER
        command.containerPort shouldBe 8080
        command.autoDeploy shouldBe true
        command.requestedBy shouldBe "admin"
        command.requestId shouldBe res.getHeader("X-Trace-Id")
    }

    @Test
    fun `developer 의 연결 요청은 403, 다른 팀은 404, 상태 조회는 viewer 도 된다`() {
        mvc
            .post("/api/teams/team-a/apps") {
                mvc.xsrf(user("dev", "tenant-team-a"))()
                contentType = MediaType.APPLICATION_JSON
                content = body
            }.andExpect { jsonPath("$.code") { value("ACCESS_DENIED") } }
        mvc
            .post("/api/teams/team-b/apps") {
                mvc.xsrf(user("admin", "tenant-team-a"))()
                contentType = MediaType.APPLICATION_JSON
                content = body
            }.andExpect { jsonPath("$.code") { value("NOT_FOUND") } }
        mvc.get("/api/teams/team-a/apps/web/connection") { with(user("viewer-a", "tenant-team-a")) }.andExpect {
            status { isOk() }
            jsonPath("$.state") { value("WAITING_RECONCILE") }
            jsonPath("$.environments[0]") { value("alpha") }
            jsonPath("$.ciJob") { value(false) }
        }
        mvc.get("/api/teams/team-b/apps/web/connection") { with(user("viewer-a", "tenant-team-a")) }.andExpect {
            jsonPath("$.code") { value("NOT_FOUND") }
        }
    }

    @Test
    fun `저장소 주소·워크로드 형식이 틀리면 400, 이미 있는 앱은 409 다`() {
        val admin = user("admin", "tenant-team-a")
        val xsrf = mvc.xsrf(admin)
        mvc
            .post("/api/teams/team-a/apps") {
                xsrf()
                contentType = MediaType.APPLICATION_JSON
                content = """{"app":"web","sourceRepository":"https://gitlab.com/o/r"}"""
            }.andExpect { jsonPath("$.code") { value("INVALID_IDENTIFIER") } }
        mvc
            .post("/api/teams/team-a/apps") {
                xsrf()
                contentType = MediaType.APPLICATION_JSON
                content = """{"app":"web","sourceRepository":"o/r","workloadType":"cronjob"}"""
            }.andExpect { jsonPath("$.code") { value("CONNECT_REQUEST_INVALID") } }
        mvc
            .post("/api/teams/team-a/apps") {
                xsrf()
                contentType = MediaType.APPLICATION_JSON
                content = """{"app":"dup","sourceRepository":"o/r"}"""
            }.andExpect {
                status { isConflict() }
                jsonPath("$.code") { value("APP_ALREADY_CONNECTED") }
            }
    }

    @Test
    fun `프로비저너가 꺼진 실행에서 앱 대조 요청은 503 PROVISIONER_DISABLED 다`() {
        mvc.post("/api/teams/team-a/apps/web/reconcile", dsl = mvc.xsrf(user("admin", "tenant-team-a"))).andExpect {
            status { isServiceUnavailable() }
            jsonPath("$.code") { value("PROVISIONER_DISABLED") }
        }
    }
}
