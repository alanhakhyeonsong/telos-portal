package io.telos.portal.web

import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldEndWith
import io.telos.portal.TestPostgres
import io.telos.portal.delivery.application.port.inbound.app.AppKey
import io.telos.portal.delivery.application.port.inbound.build.BuildInPort
import io.telos.portal.delivery.application.port.inbound.build.BuildSummaryResult
import io.telos.portal.delivery.application.port.inbound.build.LogChunkResult
import io.telos.portal.delivery.application.port.inbound.build.QueueState
import io.telos.portal.delivery.application.port.inbound.build.QueueStatusResult
import io.telos.portal.delivery.domain.exception.BuildNotFoundException
import io.telos.portal.delivery.domain.model.CommitSha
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
import java.time.Instant

/**
 * 앱 상세 > 빌드 API (5-5 P5b). 빌드 포트는 가짜, 인가는 실제 정책(시험용 iam/):
 * team-a 그룹은 viewer(build:Read 만), 사용자 dev 는 developer(build:Run·Cancel), team-b 는 다른 팀이다
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestPostgres::class, BuildApiTest.Builds::class)
class BuildApiTest {
    @Autowired
    lateinit var mvc: MockMvc

    @TestConfiguration(proxyBeanMethods = false)
    class Builds {
        @Bean
        fun fakeBuilds(): BuildInPort =
            object : BuildInPort {
                override fun recent(
                    app: AppKey,
                    limit: Int,
                ) = listOf(BuildSummaryResult(42, CommitSha("1".repeat(40)), null, Instant.parse("2026-11-24T00:00:00Z"), null))

                override fun run(app: AppKey): Long = 82

                override fun queue(
                    app: AppKey,
                    queueId: Long,
                ) = if (queueId == 82L) QueueStatusResult(QueueState.STARTED, 9) else throw BuildNotFoundException()

                override fun cancel(
                    app: AppKey,
                    number: Long,
                ) {
                    if (number != 9L) throw BuildNotFoundException()
                }

                override fun log(
                    app: AppKey,
                    number: Long,
                    start: Long,
                ): LogChunkResult {
                    if (number != 9L) throw BuildNotFoundException()
                    return if (start == 0L) LogChunkResult("line1\nline2\n", 12, true) else LogChunkResult("done\n", 17, false)
                }
            }
    }

    private fun user(
        name: String,
        vararg groups: String,
    ) = oidcLogin().idToken { it.subject("sub-$name").claim("preferred_username", name).claim("groups", groups.toList()) }

    private val dev = user("dev", "tenant-team-a")
    private val viewer = user("viewer-a", "tenant-team-a")
    private val outsider = user("outsider", "tenant-team-b")
    private val base = "/api/teams/team-a/apps/web/builds"

    @Test
    fun `팀 viewer 는 목록·큐 상태를 보고 실행·중단은 403 이다`() {
        mvc.get(base) { with(viewer) }.andExpect {
            status { isOk() }
            jsonPath("$.items[0].number") { value(42) }
            jsonPath("$.items[0].result") { value(null) }
            jsonPath("$.nextCursor") { value(null) }
        }
        mvc.get("$base/queue/82") { with(viewer) }.andExpect { jsonPath("$.state") { value("STARTED") } }
        mvc.post(base, dsl = mvc.xsrf(viewer)).andExpect {
            status { isForbidden() }
            jsonPath("$.code") { value("ACCESS_DENIED") }
        }
        mvc.post("$base/9/stop", dsl = mvc.xsrf(viewer)).andExpect { status { isForbidden() } }
    }

    @Test
    fun `developer 는 실행하면 202 와 큐 상태 주소, 중단은 202 다`() {
        val res = mvc.post(base, dsl = mvc.xsrf(dev)).andReturn().response
        res.status shouldBe 202
        res.getHeader("Location")!! shouldEndWith "$base/queue/82"
        res.contentAsString shouldContain "\"queueId\":82"
        mvc.post("$base/9/stop", dsl = mvc.xsrf(dev)).andExpect { status { isAccepted() } }
        mvc.post("$base/10/stop", dsl = mvc.xsrf(dev)).andExpect {
            status { isNotFound() }
            jsonPath("$.code") { value("BUILD_NOT_FOUND") }
        }
    }

    @Test
    fun `다른 팀은 404, CSRF 없는 실행은 403, 0 이하 번호는 400 이다`() {
        mvc.get(base) { with(outsider) }.andExpect {
            status { isNotFound() }
            jsonPath("$.code") { value("NOT_FOUND") }
        }
        mvc.post(base) { with(dev) }.andExpect { jsonPath("$.code") { value("CSRF_INVALID") } }
        mvc.get("$base/queue/0") { with(viewer) }.andExpect { jsonPath("$.code") { value("INVALID_IDENTIFIER") } }
    }

    @Test
    fun `로그는 SSE 로 log 이벤트를 이어 보내고 end 로 끝낸다, 없는 빌드는 SSE 를 열기 전에 404 다`() {
        val result = mvc.get("$base/9/log") { with(viewer) }.andReturn()
        // 로그 스트림은 가상 스레드가 보낸다. end 이벤트까지 최대 5초 기다린다(조각 사이 간격 1초)
        val deadline = System.nanoTime() + 5_000_000_000
        var body = result.response.contentAsString
        while (!body.contains("event:end") && System.nanoTime() < deadline) {
            Thread.sleep(100)
            body = result.response.contentAsString
        }
        result.response.contentType!! shouldContain "text/event-stream"
        body shouldContain "event:log"
        body shouldContain "id:12"
        body shouldContain "\"text\":\"line1\\nline2\\n\""
        body shouldContain "\"text\":\"done\\n\""
        body shouldContain "event:end"
        body shouldContain "\"reason\":\"COMPLETED\""
        mvc.get("$base/10/log") { with(viewer) }.andExpect {
            status { isNotFound() }
            jsonPath("$.code") { value("BUILD_NOT_FOUND") }
        }
    }
}
