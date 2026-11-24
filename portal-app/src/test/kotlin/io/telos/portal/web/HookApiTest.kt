package io.telos.portal.web

import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import io.telos.portal.TestPostgres
import io.telos.portal.delivery.application.port.inbound.refresh.DeliveryEvent
import io.telos.portal.delivery.application.port.inbound.refresh.RefreshDeliveryInPort
import io.telos.portal.delivery.application.port.inbound.refresh.RefreshOutcome
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import org.springframework.http.MediaType
import org.springframework.test.context.ActiveProfiles
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.ResultActionsDsl
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.post
import tools.jackson.databind.json.JsonMapper

/**
 * 도구 이벤트 수신 (5-5 P4): 출처별 토큰, 출처마다 자기 경로만, 세션·CSRF 없음, 오류는 problem+json.
 * 주기 조회(도구 연결)는 시험 컨텍스트에 없으므로 이벤트 처리 포트는 기록만 하는 가짜로 둔다
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestPostgres::class, HookApiTest.FakeRefresh::class)
class HookApiTest {
    @Autowired
    lateinit var mvc: MockMvc

    @Autowired
    lateinit var events: MutableList<DeliveryEvent>

    private val json = JsonMapper()

    @TestConfiguration(proxyBeanMethods = false)
    class FakeRefresh {
        @Bean
        fun receivedEvents(): MutableList<DeliveryEvent> = mutableListOf()

        @Bean
        fun fakeRefresh(received: MutableList<DeliveryEvent>): RefreshDeliveryInPort =
            object : RefreshDeliveryInPort {
                override fun refresh(event: DeliveryEvent): RefreshOutcome {
                    received += event
                    return RefreshOutcome.REFRESHED
                }
            }
    }

    @BeforeEach
    fun clear() = events.clear()

    private fun hook(
        path: String,
        token: String?,
        body: String,
    ): ResultActionsDsl =
        mvc.post(path) {
            contentType = MediaType.APPLICATION_JSON
            content = body
            token?.let { header("Authorization", "Bearer $it") }
        }

    private fun ResultActionsDsl.problem(
        status: Int,
        code: String,
    ) {
        val res = andReturn().response
        res.status shouldBe status
        res.contentType shouldBe "application/problem+json"
        json.readTree(res.contentAsString).get("code").asString() shouldBe code
    }

    @Test
    fun `출처 토큰이 맞으면 204 이고 이벤트를 넘긴다, 세션 쿠키는 만들지 않는다`() {
        val res = hook(CI, CI_TOKEN, """{"job":"team-a/web/main"}""").andReturn().response
        res.status shouldBe 204
        res.getHeader("Set-Cookie").shouldBeNull()
        hook(CD, CD_TOKEN, """{"application":"team-a-web-alpha"}""").andReturn().response.status shouldBe 204
        events shouldBe listOf(DeliveryEvent.CiJob("team-a/web/main"), DeliveryEvent.GitOpsApplication("team-a-web-alpha"))
    }

    @Test
    fun `토큰이 없거나 틀리면 401, 다른 출처 토큰이면 403 이고 이벤트를 넘기지 않는다`() {
        hook(CI, null, """{"job":"team-a/web/main"}""").problem(401, "UNAUTHENTICATED")
        hook(CI, "wrong", """{"job":"team-a/web/main"}""").problem(401, "UNAUTHENTICATED")
        hook(CI, CD_TOKEN, """{"job":"team-a/web/main"}""").problem(403, "ACCESS_DENIED")
        hook("/hooks/other", CI_TOKEN, "{}").problem(403, "ACCESS_DENIED")
        events shouldBe emptyList()
    }

    @Test
    fun `본문 형식이 틀리면 400, 다른 메서드는 405 다`() {
        hook(CI, CI_TOKEN, """{"nope":1}""").problem(400, "BAD_REQUEST")
        mvc.get(CI) { header("Authorization", "Bearer $CI_TOKEN") }.problem(405, "METHOD_NOT_ALLOWED")
    }

    private companion object {
        const val CI = "/hooks/delivery/ci-engine"
        const val CD = "/hooks/delivery/gitops-cd"
        const val CI_TOKEN = "test-ci-engine-token"
        const val CD_TOKEN = "test-gitops-cd-token"
    }
}
