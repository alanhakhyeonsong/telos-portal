package io.telos.portal.web

import io.kotest.matchers.shouldBe
import io.telos.portal.TestPostgres
import io.telos.portal.delivery.application.port.inbound.platform.ListTenantsInPort
import io.telos.portal.delivery.application.port.inbound.platform.NextAction
import io.telos.portal.delivery.application.port.inbound.platform.PullRequestState
import io.telos.portal.delivery.application.port.inbound.platform.RegisterTenantCommand
import io.telos.portal.delivery.application.port.inbound.platform.RegistrationOptions
import io.telos.portal.delivery.application.port.inbound.platform.RegistrationPullRequest
import io.telos.portal.delivery.application.port.inbound.platform.RegistrationReceipt
import io.telos.portal.delivery.application.port.inbound.platform.RegistrationState
import io.telos.portal.delivery.application.port.inbound.platform.RegistrationStatus
import io.telos.portal.delivery.application.port.inbound.platform.RegistrationStepKey
import io.telos.portal.delivery.application.port.inbound.platform.RegistrationStepResult
import io.telos.portal.delivery.application.port.inbound.platform.StepStatus
import io.telos.portal.delivery.application.port.inbound.platform.TenantList
import io.telos.portal.delivery.application.port.inbound.platform.TenantOverview
import io.telos.portal.delivery.application.port.inbound.platform.TenantRegistrationInPort
import io.telos.portal.delivery.application.port.inbound.platform.TenantRegistrationStatusInPort
import io.telos.portal.delivery.application.port.inbound.platform.TenantRowState
import io.telos.portal.delivery.domain.exception.RegistrationInProgressException
import io.telos.portal.delivery.domain.exception.TenantNotFoundException
import io.telos.portal.delivery.domain.exception.TenantRegistrationInvalidException
import io.telos.portal.delivery.domain.model.BuildQuota
import io.telos.portal.delivery.domain.model.EnvironmentId
import io.telos.portal.delivery.domain.model.FieldViolation
import io.telos.portal.delivery.domain.model.GitRepository
import io.telos.portal.delivery.domain.model.QuotaPreset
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
import org.springframework.http.MediaType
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
                    TenantList(
                        listOf(
                            TenantOverview(
                                TenantId("team-a"),
                                GitRepository("o", "telos-gitops-team-a"),
                                listOf(EnvironmentId("alpha")),
                                2,
                                TenantRowState.READY,
                                null,
                            ),
                            TenantOverview(
                                TenantId("team-b"),
                                GitRepository("o", "telos-gitops-team-b"),
                                emptyList(),
                                0,
                                TenantRowState.READY,
                                null,
                            ),
                            TenantOverview(
                                TenantId("team-new"),
                                null,
                                emptyList(),
                                0,
                                TenantRowState.REGISTERING,
                                "https://github.com/o/telos-gitops/pull/12",
                            ),
                        ),
                        catalogAvailable = false,
                    )
            }

        @Bean
        fun fakeRegistration(calls: MutableList<String>): TenantRegistrationInPort =
            object : TenantRegistrationInPort {
                override fun options() =
                    RegistrationOptions(
                        42,
                        listOf(QuotaPreset("small", BuildQuota("2", "2", "3Gi", "5Gi"))),
                        listOf(EnvironmentId("alpha")),
                    )

                override fun register(command: RegisterTenantCommand): RegistrationReceipt {
                    calls += "register:${command.id}:${command.requestedBy}"
                    when (command.id) {
                        "Bad" -> throw TenantRegistrationInvalidException(listOf(FieldViolation("id", "팀 ID 형식이 아닙니다")))
                        "team-busy" -> throw RegistrationInProgressException("https://github.com/o/telos-gitops/pull/7")
                    }
                    return RegistrationReceipt(
                        TenantId(command.id!!),
                        RegistrationPullRequest(12, "https://github.com/o/telos-gitops/pull/12", PullRequestState.OPEN),
                    )
                }
            }

        @Bean
        fun fakeRegistrationStatus(): TenantRegistrationStatusInPort =
            object : TenantRegistrationStatusInPort {
                override fun status(tenant: TenantId): RegistrationStatus {
                    if (tenant.value == "team-none") throw TenantNotFoundException()
                    return RegistrationStatus(
                        tenant,
                        RegistrationState.PREPARING,
                        RegistrationPullRequest(12, "https://github.com/o/telos-gitops/pull/12", PullRequestState.MERGED),
                        listOf(
                            RegistrationStepResult(RegistrationStepKey.CATALOG_PR, StepStatus.DONE, "병합", emptyList()),
                            RegistrationStepResult(
                                RegistrationStepKey.RECONCILE,
                                StepStatus.UNKNOWN,
                                null,
                                listOf(NextAction.command("로컬 대조 적용", "make provision TARGET=tenants/$tenant DRY_RUN=false")),
                            ),
                        ),
                    )
                }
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
            header { string("X-Telos-Catalog", "UNAVAILABLE") }
            jsonPath("$.items.length()") { value(3) }
            jsonPath("$.items[0].tenant") { value("team-a") }
            jsonPath("$.items[0].state") { value("READY") }
            jsonPath("$.items[0].pullRequestUrl") { value(null) }
            jsonPath("$.items[2].state") { value("REGISTERING") }
            jsonPath("$.items[2].gitopsRepository") { value(null) }
            jsonPath("$.items[2].pullRequestUrl") { value("https://github.com/o/telos-gitops/pull/12") }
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

    @Test
    fun `운영자는 팀 등록 PR 을 열고 201 과 등록 상태 Location 을 받는다 (요청자는 로그인 사용자)`() {
        mvc
            .post("/api/platform/tenants") {
                val xsrf = mvc.xsrf(operator)
                xsrf()
                contentType = MediaType.APPLICATION_JSON
                content =
                    """{"id":"team-order","displayName":"주문 팀","quotaPreset":"small","targetClusters":["alpha"],
                       "gitopsRepository":true,"teamAdmins":["kim"],"reason":"이관"}"""
            }.andExpect {
                status { isCreated() }
                header { string("Location", "http://localhost/api/platform/tenants/team-order/registration") }
                jsonPath("$.tenant") { value("team-order") }
                jsonPath("$.pullRequest.number") { value(12) }
                jsonPath("$.pullRequest.url") { value("https://github.com/o/telos-gitops/pull/12") }
            }
        calls shouldBe listOf("register:team-order:op")
    }

    @Test
    fun `등록 오류는 problem+json 이고 400 은 필드별 errors, 409 진행 중은 PR 주소다`() {
        mvc
            .post("/api/platform/tenants") {
                val xsrf = mvc.xsrf(operator)
                xsrf()
                contentType = MediaType.APPLICATION_JSON
                content = """{"id":"Bad"}"""
            }.andExpect {
                status { isBadRequest() }
                jsonPath("$.code") { value("VALIDATION_FAILED") }
                jsonPath("$.errors[0].field") { value("id") }
                jsonPath("$.errors[0].message") { value("팀 ID 형식이 아닙니다") }
            }
        mvc
            .post("/api/platform/tenants") {
                val xsrf = mvc.xsrf(operator)
                xsrf()
                contentType = MediaType.APPLICATION_JSON
                content = """{"id":"team-busy"}"""
            }.andExpect {
                status { isConflict() }
                jsonPath("$.code") { value("REGISTRATION_IN_PROGRESS") }
                jsonPath("$.pullRequestUrl") { value("https://github.com/o/telos-gitops/pull/7") }
            }
    }

    @Test
    fun `팀 관리자는 팀 등록이 403 이고 등록하지 않는다, CSRF 가 없어도 403`() {
        mvc
            .post("/api/platform/tenants") {
                val xsrf = mvc.xsrf(user("admin", "tenant-team-a"))
                xsrf()
                contentType = MediaType.APPLICATION_JSON
                content = """{"id":"team-order"}"""
            }.andExpect {
                status { isForbidden() }
                jsonPath("$.code") { value("ACCESS_DENIED") }
            }
        mvc
            .post("/api/platform/tenants") {
                with(operator)
                contentType = MediaType.APPLICATION_JSON
                content = """{"id":"team-order"}"""
            }.andExpect { status { isForbidden() } }
        calls shouldBe emptyList()
    }

    @Test
    fun `등록 상태와 폼 선택지는 platform Read 이고, 없는 팀은 404 TENANT_NOT_FOUND, 형식이 틀리면 400 이다`() {
        mvc.get("/api/platform/tenants/team-order/registration") { with(operator) }.andExpect {
            status { isOk() }
            jsonPath("$.tenant") { value("team-order") }
            jsonPath("$.state") { value("PREPARING") }
            jsonPath("$.pullRequest.state") { value("MERGED") }
            jsonPath("$.steps[0].key") { value("CATALOG_PR") }
            jsonPath("$.steps[0].status") { value("DONE") }
            jsonPath("$.steps[0].actions.length()") { value(0) }
            jsonPath("$.steps[1].status") { value("UNKNOWN") }
            jsonPath("$.steps[1].detail") { value(null) }
            jsonPath("$.steps[1].actions[0].kind") { value("COMMAND") }
            jsonPath("$.steps[1].actions[0].href") { value(null) }
            jsonPath("$.steps[1].actions[0].command") { value("make provision TARGET=tenants/team-order DRY_RUN=false") }
        }
        mvc.get("/api/platform/tenants/team-none/registration") { with(operator) }.andExpect {
            status { isNotFound() }
            jsonPath("$.code") { value("TENANT_NOT_FOUND") }
        }
        mvc.get("/api/platform/tenants/Team_A/registration") { with(operator) }.andExpect {
            status { isBadRequest() }
            jsonPath("$.code") { value("INVALID_IDENTIFIER") }
        }
        mvc.get("/api/platform/tenant-registration/options") { with(operator) }.andExpect {
            status { isOk() }
            jsonPath("$.idMaxLength") { value(42) }
            jsonPath("$.quotaPresets[0].name") { value("small") }
            jsonPath("$.quotaPresets[0].requestsMemory") { value("3Gi") }
            jsonPath("$.targetClusters[0]") { value("alpha") }
        }
        mvc.get("/api/platform/tenant-registration/options") { with(user("admin", "tenant-team-a")) }.andExpect {
            status { isForbidden() }
        }
    }
}
