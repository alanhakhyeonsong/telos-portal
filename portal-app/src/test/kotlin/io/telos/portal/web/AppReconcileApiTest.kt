package io.telos.portal.web

import io.kotest.matchers.shouldBe
import io.telos.portal.TestPostgres
import io.telos.portal.provisioner.application.port.inbound.reconcile.ReconcileAppCommand
import io.telos.portal.provisioner.application.port.inbound.reconcile.ReconcileAppInPort
import io.telos.portal.provisioner.domain.exception.ProvisionerErrorCode
import io.telos.portal.provisioner.domain.model.ReconcileFailure
import io.telos.portal.provisioner.domain.model.ReconcileOutcome
import io.telos.portal.provisioner.domain.model.ReconcileReport
import io.telos.portal.provisioner.domain.model.ReconcileStep
import io.telos.portal.provisioner.domain.model.ReconcileTarget
import io.telos.portal.provisioner.domain.model.StepResult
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
import org.springframework.test.web.servlet.post

/**
 * 팀 관리자 앱 대조 API (5-5 P5f). 프로비저너 앱 대조 포트는 가짜, 인가는 실제 정책(시험용 iam/).
 * 대조는 언제나 적용(dryRun=false)이고, 실패는 실패 단계의 오류 코드다
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestPostgres::class, AppReconcileApiTest.Ports::class)
class AppReconcileApiTest {
    @Autowired
    lateinit var mvc: MockMvc

    @Autowired
    lateinit var received: MutableList<ReconcileAppCommand>

    @TestConfiguration(proxyBeanMethods = false)
    class Ports {
        @Bean
        fun receivedReconciles(): MutableList<ReconcileAppCommand> = mutableListOf()

        @Bean
        fun fakeReconcileApp(received: MutableList<ReconcileAppCommand>): ReconcileAppInPort =
            object : ReconcileAppInPort {
                override fun reconcile(command: ReconcileAppCommand): ReconcileReport {
                    received += command
                    val target = ReconcileTarget.App(command.tenant, command.app)
                    return if (command.app.value == "noapp") {
                        ReconcileReport(
                            target,
                            command.dryRun,
                            emptyList(),
                            ReconcileFailure(
                                ReconcileStep.SOURCE_REPOSITORY,
                                ProvisionerErrorCode.SCM_APP_NOT_INSTALLED,
                                "소스 저장소에 App 이 없다",
                            ),
                        )
                    } else {
                        ReconcileReport(target, command.dryRun, listOf(StepResult(ReconcileStep.CI_PIPELINE, ReconcileOutcome.CREATED)))
                    }
                }
            }
    }

    private fun user(
        name: String,
        vararg groups: String,
    ) = oidcLogin().idToken { it.subject("sub-$name").claim("preferred_username", name).claim("groups", groups.toList()) }

    @Test
    fun `team-admin 은 자기 앱 대조를 적용하고, 실패하면 실패 단계 코드다`() {
        val admin = user("admin", "tenant-team-a")
        mvc.post("/api/teams/team-a/apps/web/reconcile", dsl = mvc.xsrf(admin)).andExpect {
            status { isOk() }
            jsonPath("$.target") { value("team-a/web") }
            jsonPath("$.changed") { value(true) }
        }
        received.last().dryRun shouldBe false
        mvc.post("/api/teams/team-a/apps/noapp/reconcile", dsl = mvc.xsrf(admin)).andExpect {
            status { isConflict() }
            jsonPath("$.code") { value("SCM_APP_NOT_INSTALLED") }
        }
    }

    @Test
    fun `developer 는 403, 다른 팀은 404, CSRF 없으면 403 이다`() {
        val count = received.size
        mvc.post("/api/teams/team-a/apps/web/reconcile", dsl = mvc.xsrf(user("dev", "tenant-team-a"))).andExpect {
            jsonPath("$.code") { value("ACCESS_DENIED") }
        }
        mvc.post("/api/teams/team-b/apps/web/reconcile", dsl = mvc.xsrf(user("admin", "tenant-team-a"))).andExpect {
            jsonPath("$.code") { value("NOT_FOUND") }
        }
        mvc.post("/api/teams/team-a/apps/web/reconcile") { with(user("admin", "tenant-team-a")) }.andExpect {
            jsonPath("$.code") { value("CSRF_INVALID") }
        }
        received.size shouldBe count
    }
}
