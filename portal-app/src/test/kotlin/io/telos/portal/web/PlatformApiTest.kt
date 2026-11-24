package io.telos.portal.web

import io.kotest.matchers.shouldBe
import io.telos.portal.TestPostgres
import io.telos.portal.delivery.application.port.inbound.platform.ListTenantsInPort
import io.telos.portal.delivery.application.port.inbound.platform.TenantOverview
import io.telos.portal.delivery.domain.model.EnvironmentId
import io.telos.portal.delivery.domain.model.GitRepository
import io.telos.portal.delivery.domain.model.TenantId
import io.telos.portal.provisioner.application.port.inbound.reconcile.ReconcileAllInPort
import io.telos.portal.provisioner.application.port.inbound.reconcile.ReconcileAppCommand
import io.telos.portal.provisioner.application.port.inbound.reconcile.ReconcileAppInPort
import io.telos.portal.provisioner.application.port.inbound.reconcile.ReconcileTenantInPort
import io.telos.portal.provisioner.domain.exception.ProvisionerErrorCode
import io.telos.portal.provisioner.domain.model.ReconcileAllReport
import io.telos.portal.provisioner.domain.model.ReconcileFailure
import io.telos.portal.provisioner.domain.model.ReconcileOutcome
import io.telos.portal.provisioner.domain.model.ReconcileReport
import io.telos.portal.provisioner.domain.model.ReconcileStep
import io.telos.portal.provisioner.domain.model.ReconcileTarget
import io.telos.portal.provisioner.domain.model.StepResult
import org.junit.jupiter.api.BeforeEach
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
import org.springframework.test.web.servlet.post
import io.telos.portal.provisioner.domain.model.AppName as ProvisionerAppName
import io.telos.portal.provisioner.domain.model.TenantId as ProvisionerTenantId

/**
 * 운영 API (5-5 P5g): 테넌트 목록(platform:Read), 대조 실행(platform:Reconcile). 포트는 가짜, 인가는 실제 정책(시험용 iam/):
 * 운영자(telos-operators)만 platform 제품이 켜지고, 팀 관리자는 자기 팀이어도 거부된다(플랫폼 리소스라 404 가 아니라 403)
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestPostgres::class, PlatformApiTest.Ports::class)
class PlatformApiTest {
    @Autowired
    lateinit var mvc: MockMvc

    @Autowired
    lateinit var calls: MutableList<String>

    @TestConfiguration(proxyBeanMethods = false)
    class Ports {
        @Bean
        fun platformCalls(): MutableList<String> = mutableListOf()

        @Bean
        fun fakeTenants(): ListTenantsInPort =
            object : ListTenantsInPort {
                override fun tenants() =
                    listOf(
                        TenantOverview(TenantId("team-a"), GitRepository("o", "telos-gitops-team-a"), listOf(EnvironmentId("alpha")), 2),
                        TenantOverview(TenantId("team-b"), GitRepository("o", "telos-gitops-team-b"), emptyList(), 0),
                    )
            }

        @Bean
        fun fakeReconcileTenant(calls: MutableList<String>): ReconcileTenantInPort =
            object : ReconcileTenantInPort {
                override fun reconcile(
                    tenant: ProvisionerTenantId,
                    dryRun: Boolean,
                ): ReconcileReport {
                    calls += "tenant:${tenant.value}:$dryRun"
                    return report(ReconcileTarget.Tenant(tenant), dryRun, fail = tenant.value == "broken")
                }
            }

        @Bean
        fun fakeReconcileApp(calls: MutableList<String>): ReconcileAppInPort =
            object : ReconcileAppInPort {
                override fun reconcile(command: ReconcileAppCommand): ReconcileReport {
                    calls += "app:${command.tenant.value}/${command.app.value}:${command.dryRun}"
                    return report(ReconcileTarget.App(command.tenant, command.app), command.dryRun, fail = false)
                }
            }

        @Bean
        fun fakeReconcileAll(calls: MutableList<String>): ReconcileAllInPort =
            object : ReconcileAllInPort {
                override fun reconcileAll(dryRun: Boolean): ReconcileAllReport {
                    calls += "all:$dryRun"
                    val a = ProvisionerTenantId("team-a")
                    return ReconcileAllReport(
                        dryRun,
                        listOf(
                            report(ReconcileTarget.Tenant(a), dryRun, fail = false),
                            report(ReconcileTarget.App(a, ProvisionerAppName("web")), dryRun, fail = true),
                        ),
                    )
                }
            }

        private fun report(
            target: ReconcileTarget,
            dryRun: Boolean,
            fail: Boolean,
        ) = ReconcileReport(
            target,
            dryRun,
            listOf(StepResult(ReconcileStep.IDENTITY, if (dryRun) ReconcileOutcome.UNCHANGED else ReconcileOutcome.CREATED)),
            if (fail) {
                ReconcileFailure(
                    ReconcileStep.BUILD_NAMESPACE,
                    ProvisionerErrorCode.BUILD_NAMESPACE_NOT_READY,
                    "빌드 네임스페이스가 없다",
                )
            } else {
                null
            },
        )
    }

    @BeforeEach
    fun reset() = calls.clear()

    private fun user(
        name: String,
        vararg groups: String,
    ) = oidcLogin().idToken { it.subject("sub-$name").claim("preferred_username", name).claim("groups", groups.toList()) }

    private val operator get() = user("op", "telos-operators")

    @Test
    fun `운영자는 테넌트 목록을 보고, 팀 관리자는 자기 팀이 있어도 403 이다`() {
        mvc.get("/api/platform/tenants") { with(operator) }.andExpect {
            status { isOk() }
            jsonPath("$.items.length()") { value(2) }
            jsonPath("$.items[0].tenant") { value("team-a") }
            jsonPath("$.items[0].gitopsRepository") { value("o/telos-gitops-team-a") }
            jsonPath("$.items[0].environments[0]") { value("alpha") }
            jsonPath("$.items[0].apps") { value(2) }
            jsonPath("$.nextCursor") { value(null) }
        }
        mvc.get("/api/platform/tenants") { with(user("admin", "tenant-team-a")) }.andExpect {
            status { isForbidden() }
            jsonPath("$.code") { value("ACCESS_DENIED") }
        }
    }

    @Test
    fun `대조는 기본이 드라이런이고 dryRun=false 일 때만 적용한다`() {
        mvc.post("/api/platform/tenants/team-a/reconcile", dsl = mvc.xsrf(operator)).andExpect {
            status { isOk() }
            jsonPath("$.target") { value("team-a") }
            jsonPath("$.dryRun") { value(true) }
            jsonPath("$.changed") { value(false) }
        }
        mvc.post("/api/platform/tenants/team-a/reconcile?dryRun=false", dsl = mvc.xsrf(operator)).andExpect {
            status { isOk() }
            jsonPath("$.changed") { value(true) }
        }
        mvc.post("/api/platform/tenants/team-a/apps/web/reconcile?dryRun=false", dsl = mvc.xsrf(operator)).andExpect {
            status { isOk() }
            jsonPath("$.target") { value("team-a/web") }
        }
        calls shouldBe listOf("tenant:team-a:true", "tenant:team-a:false", "app:team-a/web:false")
    }

    @Test
    fun `대조 실패는 422 와 대조 보고서이고, 전체 대조는 실패 대상 수를 준다`() {
        mvc.post("/api/platform/tenants/broken/reconcile", dsl = mvc.xsrf(operator)).andExpect {
            status { isEqualTo(422) }
            jsonPath("$.failure.step") { value("BUILD_NAMESPACE") }
            jsonPath("$.failure.code") { value("BUILD_NAMESPACE_NOT_READY") }
        }
        mvc.post("/api/platform/reconcile", dsl = mvc.xsrf(operator)).andExpect {
            status { isEqualTo(422) }
            jsonPath("$.dryRun") { value(true) }
            jsonPath("$.reports.length()") { value(2) }
            jsonPath("$.failures") { value(1) }
        }
    }

    @Test
    fun `운영자가 아니면 403, CSRF 가 없으면 403, 식별자 형식이 틀리면 400 이고 대조는 돌지 않는다`() {
        mvc.post("/api/platform/reconcile", dsl = mvc.xsrf(user("admin", "tenant-team-a"))).andExpect {
            status { isForbidden() }
            jsonPath("$.code") { value("ACCESS_DENIED") }
        }
        mvc.post("/api/platform/reconcile") { with(operator) }.andExpect { status { isForbidden() } }
        mvc.post("/api/platform/tenants/Team_A/reconcile", dsl = mvc.xsrf(operator)).andExpect {
            status { isBadRequest() }
            jsonPath("$.code") { value("INVALID_IDENTIFIER") }
        }
        calls shouldBe emptyList()
    }
}
