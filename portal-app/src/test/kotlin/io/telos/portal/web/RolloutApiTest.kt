package io.telos.portal.web

import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldEndWith
import io.telos.portal.TestPostgres
import io.telos.portal.delivery.application.port.inbound.rollout.GetRolloutInPort
import io.telos.portal.delivery.application.port.inbound.rollout.RolloutActionCommand
import io.telos.portal.delivery.application.port.inbound.rollout.RolloutActionInPort
import io.telos.portal.delivery.application.port.inbound.rollout.RolloutActionResult
import io.telos.portal.delivery.application.port.inbound.rollout.RolloutResult
import io.telos.portal.delivery.application.port.inbound.strategy.ChangeDeliveryStrategyInPort
import io.telos.portal.delivery.application.port.inbound.strategy.ChangeStrategyCommand
import io.telos.portal.delivery.application.port.inbound.strategy.StrategyChangeMode
import io.telos.portal.delivery.application.port.inbound.strategy.StrategyChangeResult
import io.telos.portal.delivery.domain.exception.RolloutStateConflictException
import io.telos.portal.delivery.domain.model.AppName
import io.telos.portal.delivery.domain.model.CanaryWeightProgress
import io.telos.portal.delivery.domain.model.CommitSha
import io.telos.portal.delivery.domain.model.DeliveryKey
import io.telos.portal.delivery.domain.model.DeliveryRecord
import io.telos.portal.delivery.domain.model.DeliveryScope
import io.telos.portal.delivery.domain.model.DeliveryStrategy
import io.telos.portal.delivery.domain.model.EnvironmentId
import io.telos.portal.delivery.domain.model.QuotaWarning
import io.telos.portal.delivery.domain.model.QuotaWarningKind
import io.telos.portal.delivery.domain.model.RolloutAction
import io.telos.portal.delivery.domain.model.RolloutPhase
import io.telos.portal.delivery.domain.model.RolloutView
import io.telos.portal.delivery.domain.model.StrategySwitch
import io.telos.portal.delivery.domain.model.StrategySwitchStage
import io.telos.portal.delivery.domain.model.TenantId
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
import org.springframework.test.web.servlet.put
import java.time.Instant

/**
 * 점진 배포 API (ADR 0035). 포트는 가짜, 인가는 실제 정책(시험용 iam/):
 * developer(dev) 는 전략 변경 Alpha, 진행 Alpha·Beta, 중단 모든 대상 환경. release-manager(rm) 는 Prod 진행. viewer 는 조회만, team-b 는 다른 팀
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestPostgres::class, RolloutApiTest.Ports::class)
class RolloutApiTest {
    @Autowired
    lateinit var mvc: MockMvc

    @Autowired
    lateinit var actions: MutableList<RolloutActionCommand>

    @Autowired
    lateinit var changes: MutableList<ChangeStrategyCommand>

    @TestConfiguration(proxyBeanMethods = false)
    class Ports {
        @Bean
        fun receivedActions(): MutableList<RolloutActionCommand> = mutableListOf()

        @Bean
        fun receivedChanges(): MutableList<ChangeStrategyCommand> = mutableListOf()

        @Bean
        fun fakeGetRollout(): GetRolloutInPort =
            object : GetRolloutInPort {
                override fun rollout(scope: DeliveryScope) =
                    RolloutResult(
                        RolloutView(
                            DeliveryStrategy.CANARY,
                            false,
                            RolloutPhase.PAUSED,
                            false,
                            1,
                            5,
                            20,
                            0,
                            null,
                            null,
                            null,
                            "img@sha256:old",
                            "img@sha256:new",
                            Instant.parse("2026-11-30T01:00:00Z"),
                            true,
                            Instant.parse("2026-11-30T01:01:00Z"),
                            CanaryWeightProgress(listOf(20, 50, 100), 1),
                        ),
                        StrategySwitch(StrategySwitchStage.STRATEGY_SWITCH_STALLED, Instant.parse("2026-11-30T00:00:00Z")),
                    )

                override fun forDelivery(record: DeliveryRecord): RolloutView? = null
            }

        @Bean
        fun fakeRolloutAction(received: MutableList<RolloutActionCommand>): RolloutActionInPort =
            object : RolloutActionInPort {
                override fun act(command: RolloutActionCommand): RolloutActionResult {
                    received += command
                    if (command.scope.app.value == "busy") {
                        throw RolloutStateConflictException(command.action, DeliveryStrategy.BLUE_GREEN, RolloutPhase.HEALTHY)
                    }
                    val abort = command.action == RolloutAction.ABORT
                    return RolloutActionResult(
                        command.action,
                        RolloutPhase.PAUSED,
                        null,
                        abort,
                        if (abort) DeliveryKey(command.scope, CommitSha("1".repeat(40)), 17) else null,
                    )
                }
            }

        @Bean
        fun fakeStrategy(received: MutableList<ChangeStrategyCommand>): ChangeDeliveryStrategyInPort =
            object : ChangeDeliveryStrategyInPort {
                override fun configureEnvironment(
                    tenant: TenantId,
                    app: AppName,
                ) = EnvironmentId(if (app.value == "prod-only") "prod" else "alpha")

                override fun change(command: ChangeStrategyCommand): StrategyChangeResult {
                    received += command
                    return StrategyChangeResult(
                        command.strategy,
                        false,
                        StrategyChangeMode.COMMIT,
                        CommitSha("c".repeat(40)),
                        null,
                        listOf(QuotaWarning(EnvironmentId("alpha"), QuotaWarningKind.INSUFFICIENT, "pods", "2", "1", null)),
                    )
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
    ) = "/api/teams/$team/apps/$app/environments/$env/rollout"

    @Test
    fun `viewer 는 Rollout 상태를 본다 (불일치·전환 멈춤 포함), 다른 팀은 404`() {
        mvc.get(path("alpha")) { with(user("viewer-a", "tenant-team-a")) }.andExpect {
            status { isOk() }
            jsonPath("$.strategy") { value("CANARY") }
            jsonPath("$.phase") { value("PAUSED") }
            jsonPath("$.trafficMismatch") { value(true) }
            jsonPath("$.routeNotReady") { value(false) }
            jsonPath("$.totalSteps") { value(5) }
            jsonPath("$.weightSteps[2]") { value(100) }
            jsonPath("$.currentWeightStep") { value(1) }
            jsonPath("$.strategySwitch.stage") { value("STRATEGY_SWITCH_STALLED") }
        }
        mvc.get(path("alpha", team = "team-b")) { with(user("viewer-a", "tenant-team-a")) }.andExpect {
            jsonPath("$.code") { value("NOT_FOUND") }
        }
    }

    private fun act(
        env: String,
        action: String,
        login: org.springframework.test.web.servlet.request.RequestPostProcessor,
        app: String = "web",
    ) = mvc.post(path(env, app) + "/actions") {
        mvc.xsrf(login)()
        contentType = MediaType.APPLICATION_JSON
        content = """{"action":"$action"}"""
    }

    @Test
    fun `developer 는 Alpha 진행과 Prod 중단을 하고, Prod 진행은 403 이다`() {
        val dev = user("dev", "tenant-team-a")
        act("alpha", "ADVANCE", dev).andExpect {
            status { isOk() }
            jsonPath("$.rollbackSuggested") { value(false) }
        }
        actions.last().requestedBy shouldBe "dev"
        act("prod", "ABORT", dev).andExpect {
            status { isOk() }
            jsonPath("$.rollbackSuggested") { value(true) }
            jsonPath("$.rollbackTargetCommitSha") { value("1".repeat(40)) }
            jsonPath("$.rollbackTargetBuildNumber") { value(17) }
        }
        act("prod", "PROMOTE_FULL", dev).andExpect { jsonPath("$.code") { value("ACCESS_DENIED") } }
        act("prod", "PROMOTE_FULL", user("rm", "tenant-team-a")).andExpect { status { isOk() } }
        act("alpha", "ABORT", user("viewer-a", "tenant-team-a")).andExpect { jsonPath("$.code") { value("ACCESS_DENIED") } }
    }

    @Test
    fun `모르는 동작은 400, 상태가 맞지 않으면 409`() {
        val dev = user("dev", "tenant-team-a")
        act("alpha", "SKIP", dev).andExpect {
            status { isBadRequest() }
            jsonPath("$.code") { value("ROLLOUT_REQUEST_INVALID") }
        }
        act("alpha", "ADVANCE", dev, app = "busy").andExpect {
            status { isConflict() }
            jsonPath("$.code") { value("ROLLOUT_STATE_CONFLICT") }
        }
    }

    private fun strategy(
        login: org.springframework.test.web.servlet.request.RequestPostProcessor,
        body: String,
        app: String = "web",
    ) = mvc.put("/api/teams/team-a/apps/$app/strategy") {
        mvc.xsrf(login)()
        contentType = MediaType.APPLICATION_JSON
        content = body
    }

    @Test
    fun `developer 는 자동 배포 환경이 Alpha 인 앱의 전략을 바꾼다 (202, 쿼터 경고), Prod 가 자동 배포 환경이면 403`() {
        val dev = user("dev", "tenant-team-a")
        val res =
            strategy(dev, """{"strategy":"CANARY","preset":"FAST","manualGate":false}""")
                .andExpect {
                    status { isAccepted() }
                    jsonPath("$.mode") { value("COMMIT") }
                    jsonPath("$.warnings[0].resource") { value("pods") }
                    jsonPath("$.warnings[0].kind") { value("INSUFFICIENT") }
                }.andReturn()
                .response
        res.getHeader("Location")!! shouldEndWith "/api/teams/team-a/apps/web/environments/alpha/rollout"
        val command = changes.last()
        command.strategy shouldBe DeliveryStrategy.CANARY
        command.manualGate shouldBe false
        command.requestedBy shouldBe "dev"
        strategy(dev, """{"strategy":"BLUE_GREEN"}""", app = "prod-only").andExpect { jsonPath("$.code") { value("ACCESS_DENIED") } }
        strategy(dev, """{"strategy":"RECREATE"}""").andExpect { jsonPath("$.code") { value("ROLLOUT_REQUEST_INVALID") } }
        strategy(
            user("viewer-a", "tenant-team-a"),
            """{"strategy":"ROLLING"}""",
        ).andExpect { jsonPath("$.code") { value("ACCESS_DENIED") } }
    }
}
