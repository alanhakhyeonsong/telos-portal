package io.telos.portal.web

import io.kotest.matchers.shouldBe
import io.telos.portal.TestPostgres
import io.telos.portal.delivery.application.port.inbound.app.ListAppsInPort
import io.telos.portal.delivery.application.port.outbound.cd.AppSyncState
import io.telos.portal.delivery.application.port.outbound.cd.SyncStateOutPort
import io.telos.portal.delivery.application.service.ListAppsUseCase
import io.telos.portal.delivery.application.service.support.DeployEnvPolicy
import io.telos.portal.delivery.application.service.support.PollSettings
import io.telos.portal.delivery.domain.model.AppName
import io.telos.portal.delivery.domain.model.CommitSha
import io.telos.portal.delivery.domain.model.DeliveryScope
import io.telos.portal.delivery.domain.model.EnvironmentId
import io.telos.portal.delivery.domain.model.GitRepository
import io.telos.portal.delivery.domain.model.HealthStatus
import io.telos.portal.delivery.domain.model.SyncStatus
import io.telos.portal.delivery.domain.model.TenantId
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
import org.springframework.test.web.servlet.request.RequestPostProcessor
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper
import java.time.Instant

/**
 * GET /api/apps (5-5 P5a). 도구 연결은 시험 컨텍스트에 없으므로 GitOps 도구 포트만 가짜로 두고 유스케이스·인가는 실제 것을 쓴다.
 * 시험 정책: team-a 그룹은 viewer, 운영자(telos-operators)는 platform:* 만 있다
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestPostgres::class, AppListApiTest.Apps::class)
class AppListApiTest {
    @Autowired
    lateinit var mvc: MockMvc

    private val json = JsonMapper()

    @TestConfiguration(proxyBeanMethods = false)
    class Apps {
        @Bean
        fun listApps(): ListAppsInPort =
            ListAppsUseCase(
                object : SyncStateOutPort {
                    override fun applications() =
                        listOf(
                            state("team-a", "web", "alpha"),
                            state("team-a", "web", "prod"),
                            state("team-a", "gopher-api", "alpha", revision = null),
                            state("team-b", "api", "alpha"),
                        )

                    override fun application(name: String): AppSyncState? = null

                    override fun application(scope: DeliveryScope): AppSyncState? = null
                },
                DeployEnvPolicy(PollSettings(EnvironmentId("alpha"))),
            )

        private fun state(
            tenant: String,
            app: String,
            env: String,
            revision: CommitSha? = CommitSha("9".repeat(40)),
        ) = AppSyncState(
            DeliveryScope(TenantId(tenant), AppName(app), EnvironmentId(env)),
            GitRepository("o", "telos-gitops-$tenant"),
            revision,
            SyncStatus.SYNCED,
            HealthStatus.HEALTHY,
            false,
            Instant.parse("2026-11-24T00:00:00Z"),
        )
    }

    private fun user(
        name: String,
        vararg groups: String,
    ) = oidcLogin().idToken { it.subject("sub-$name").claim("preferred_username", name).claim("groups", groups.toList()) }

    private fun apps(
        login: RequestPostProcessor,
        vararg params: Pair<String, String>,
    ): JsonNode {
        val res =
            mvc
                .get("/api/apps") {
                    with(login)
                    params.forEach { (k, v) -> param(k, v) }
                }.andExpect { status { isOk() } }
                .andReturn()
                .response
        return json.readTree(res.contentAsString)
    }

    @Test
    fun `팀 사용자는 자기 팀 앱만 환경별 상태와 함께 본다`() {
        val body = apps(user("viewer-a", "tenant-team-a"))
        body.get("items").size() shouldBe 2
        val web = body.get("items").get(1)
        web.get("tenant").asString() shouldBe "team-a"
        web.get("app").asString() shouldBe "web"
        (0 until web.get("environments").size()).map {
            web
                .get("environments")
                .get(it)
                .get("environment")
                .asString()
        } shouldBe
            listOf("alpha", "prod")
        web
            .get("environments")
            .get(0)
            .get("syncStatus")
            .asString() shouldBe "SYNCED"
        // 라벨이 없는 Application 은 설정 기본값(alpha)만 자동 배포 환경이다
        (0 until 2).map {
            web
                .get("environments")
                .get(it)
                .get("deployEnv")
                .asBoolean()
        } shouldBe listOf(true, false)
        body.get("nextCursor").isNull shouldBe true
    }

    @Test
    fun `첫 빌드 전(동기화 리비전 없음) 앱도 목록에 있고 배포 전으로 표시한다`() {
        val items = apps(user("viewer-a", "tenant-team-a")).get("items")
        val gopher = items.get(0)
        gopher.get("app").asString() shouldBe "gopher-api"
        val env = gopher.get("environments").get(0)
        env.get("environment").asString() shouldBe "alpha"
        env.get("awaitingFirstDeploy").asBoolean() shouldBe true
        // 대조군: 리비전이 있는 앱은 배포 전이 아니다
        items
            .get(1)
            .get("environments")
            .get(0)
            .get("awaitingFirstDeploy")
            .asBoolean() shouldBe false
    }

    @Test
    fun `운영자는 모든 팀을 범위로 하지만 팀 앱 읽기 권한이 없어 빈 목록이다`() {
        apps(user("op", "telos-operators")).get("items").size() shouldBe 0
    }

    @Test
    fun `팀이 없는 사용자는 빈 목록, 깨진 cursor 는 400`() {
        apps(user("nobody")).get("items").size() shouldBe 0
        mvc
            .get("/api/apps") {
                with(user("viewer-a", "tenant-team-a"))
                param("cursor", "!!")
            }.andExpect {
                status { isBadRequest() }
                jsonPath("$.code") { value("INVALID_PAGE_REQUEST") }
            }
    }
}
