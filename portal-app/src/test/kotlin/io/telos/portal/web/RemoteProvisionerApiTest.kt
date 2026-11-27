package io.telos.portal.web

import com.github.tomakehurst.wiremock.WireMockServer
import com.github.tomakehurst.wiremock.client.WireMock.aResponse
import com.github.tomakehurst.wiremock.client.WireMock.equalTo
import com.github.tomakehurst.wiremock.client.WireMock.post
import com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor
import com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo
import com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo
import com.github.tomakehurst.wiremock.core.WireMockConfiguration.options
import io.kotest.matchers.shouldBe
import io.telos.portal.TestPostgres
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Import
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.oidcLogin
import org.springframework.test.context.ActiveProfiles
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.post
import java.nio.file.Files

/**
 * BFF → 클러스터 안 프로비저너 원격 호출 (계획 provisioner-in-cluster A3, telos.portal.provisioner.remote-url).
 * 원격 프로비저너는 WireMock 이다. 인가는 BFF 가 하고(운영자만), 원격에는 projected 토큰·요청자를 싣는다.
 * 응답 형식은 같은 실행의 프로비저너와 같다: 보고서(200·422), 409 RECONCILE_IN_PROGRESS(보유자), 닿지 않으면 503 PROVISIONER_UNAVAILABLE
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestPostgres::class)
class RemoteProvisionerApiTest {
    @Autowired
    lateinit var mvc: MockMvc

    companion object {
        private val remote = WireMockServer(options().dynamicPort()).apply { start() }
        private val tokenFile =
            Files.createTempFile("provisioner-token", "").also { Files.writeString(it, "sa-token-1\n") }

        @JvmStatic
        @DynamicPropertySource
        fun props(registry: DynamicPropertyRegistry) {
            registry.add("telos.portal.provisioner.remote-url") { remote.baseUrl() }
            registry.add("telos.portal.provisioner.token-file") { tokenFile.toString() }
        }

        @JvmStatic
        @AfterAll
        fun stop() {
            remote.stop()
            Files.deleteIfExists(tokenFile)
        }

        private const val REPORT =
            """{"target":"team-a","dryRun":false,"changed":true,
               "steps":[{"step":"IDENTITY","outcome":"CREATED","detail":null}],"failure":null}"""
    }

    @BeforeEach
    fun reset() = remote.resetAll()

    private val operator
        get() = oidcLogin().idToken { it.subject("sub-op").claim("preferred_username", "op").claim("groups", listOf("telos-operators")) }

    @Test
    fun `운영자 적용은 원격 프로비저너를 SA 토큰과 요청자로 부르고 보고서를 그대로 준다`() {
        remote.stubFor(
            post(urlPathEqualTo("/internal/provisioner/tenants/team-a"))
                .willReturn(aResponse().withHeader("Content-Type", "application/json").withBody(REPORT)),
        )
        mvc.post("/api/platform/tenants/team-a/reconcile?dryRun=false", dsl = mvc.xsrf(operator)).andExpect {
            status { isOk() }
            jsonPath("$.target") { value("team-a") }
            jsonPath("$.changed") { value(true) }
            jsonPath("$.steps[0].outcome") { value("CREATED") }
        }
        remote.verify(
            postRequestedFor(urlEqualTo("/internal/provisioner/tenants/team-a?dryRun=false"))
                .withHeader("Authorization", equalTo("Bearer sa-token-1"))
                .withHeader("X-Telos-Requested-By", equalTo("op")),
        )
    }

    @Test
    fun `대조 실패 보고서는 422 그대로, 앱 대조도 같은 원격을 쓴다`() {
        remote.stubFor(
            post(urlPathEqualTo("/internal/provisioner/tenants/team-a/apps/web")).willReturn(
                aResponse().withStatus(422).withHeader("Content-Type", "application/json").withBody(
                    """{"target":"team-a/web","dryRun":true,"changed":false,"steps":[],
                       "failure":{"step":"SOURCE_REPOSITORY","code":"SCM_APP_NOT_INSTALLED","message":"App 미설치"}}""",
                ),
            ),
        )
        mvc.post("/api/platform/tenants/team-a/apps/web/reconcile", dsl = mvc.xsrf(operator)).andExpect {
            status { isEqualTo(422) }
            jsonPath("$.target") { value("team-a/web") }
            jsonPath("$.failure.code") { value("SCM_APP_NOT_INSTALLED") }
        }
    }

    @Test
    fun `다른 적용이 Lease 를 잡고 있으면 409 RECONCILE_IN_PROGRESS 와 보유자를 그대로 전한다`() {
        remote.stubFor(
            post(urlPathEqualTo("/internal/provisioner/tenants/team-a")).willReturn(
                aResponse().withStatus(409).withHeader("Content-Type", "application/problem+json").withBody(
                    """{"status":409,"code":"RECONCILE_IN_PROGRESS","detail":"진행 중 (보유자 local:alice)","holder":"local:alice"}""",
                ),
            ),
        )
        mvc.post("/api/platform/tenants/team-a/reconcile?dryRun=false", dsl = mvc.xsrf(operator)).andExpect {
            status { isConflict() }
            content { contentTypeCompatibleWith("application/problem+json") }
            jsonPath("$.code") { value("RECONCILE_IN_PROGRESS") }
            jsonPath("$.holder") { value("local:alice") }
            jsonPath("$.detail") { value("다른 대조 적용이 진행 중입니다 (보유자 local:alice). 끝난 뒤 다시 요청하세요") }
        }
    }

    @Test
    fun `원격이 거절(401)·실패(503)하거나 모르는 본문이면 503 PROVISIONER_UNAVAILABLE 이다`() {
        listOf(
            aResponse().withStatus(401).withBody("""{"code":"UNAUTHENTICATED"}"""),
            aResponse().withStatus(503).withBody("""{"code":"PROVISIONER_UNAVAILABLE"}"""),
            aResponse().withStatus(200).withBody("""{"target":"team-a","steps":[{"step":"NEW_STEP"}]}"""),
        ).forEach { response ->
            remote.stubFor(post(urlPathEqualTo("/internal/provisioner/tenants/team-a")).willReturn(response))
            mvc.post("/api/platform/tenants/team-a/reconcile", dsl = mvc.xsrf(operator)).andExpect {
                status { isServiceUnavailable() }
                content { contentTypeCompatibleWith("application/problem+json") }
                jsonPath("$.code") { value("PROVISIONER_UNAVAILABLE") }
                jsonPath("$.instance") { value("/api/platform/tenants/team-a/reconcile") }
                jsonPath("$.traceId") { exists() }
                header { exists("X-Trace-Id") }
            }
        }
    }

    @Test
    fun `운영자가 아니면 원격을 부르지 않는다`() {
        val admin =
            oidcLogin().idToken {
                it
                    .subject(
                        "sub-a",
                    ).claim("preferred_username", "admin")
                    .claim("groups", listOf("tenant-team-a"))
            }
        mvc.post("/api/platform/tenants/team-a/reconcile?dryRun=false", dsl = mvc.xsrf(admin)).andExpect { status { isForbidden() } }
        remote.findAll(postRequestedFor(urlPathEqualTo("/internal/provisioner/tenants/team-a"))).size shouldBe 0
    }
}
