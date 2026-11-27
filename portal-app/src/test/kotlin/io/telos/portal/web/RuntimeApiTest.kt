package io.telos.portal.web

import io.kotest.matchers.string.shouldContain
import io.telos.portal.TestPostgres
import io.telos.portal.runtime.application.port.inbound.logs.PodLogInPort
import io.telos.portal.runtime.application.port.inbound.logs.PodLogQuery
import io.telos.portal.runtime.application.port.inbound.status.RuntimeStatusInPort
import io.telos.portal.runtime.application.port.outbound.cluster.LogStream
import io.telos.portal.runtime.application.port.outbound.cluster.PodState
import io.telos.portal.runtime.application.port.outbound.cluster.RuntimeSnapshot
import io.telos.portal.runtime.domain.exception.PodNotFoundException
import io.telos.portal.runtime.domain.model.RuntimeScope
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
import java.io.PipedInputStream
import java.io.PipedOutputStream

/**
 * 앱 상세 > 런타임 API (5-5 P5d). 포트는 가짜, 인가는 실제 정책(시험용 iam/):
 * team-a 그룹은 viewer(runtime:Read 만, ReadLogs 는 *:Read 에 들지 않는다), 사용자 dev 는 developer(runtime:ReadLogs), team-b 는 다른 팀
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestPostgres::class, RuntimeApiTest.Ports::class)
class RuntimeApiTest {
    @Autowired
    lateinit var mvc: MockMvc

    @TestConfiguration(proxyBeanMethods = false)
    class Ports {
        @Bean
        fun fakeStatus(): RuntimeStatusInPort =
            object : RuntimeStatusInPort {
                override fun status(scope: RuntimeScope) =
                    RuntimeSnapshot(
                        emptyList(),
                        emptyList(),
                        listOf(PodState("web-1", "Running", "node-1", null, "web-abc", true, 0, emptyList())),
                        emptyList(),
                    )
            }

        @Bean
        fun fakeLogs(): PodLogInPort =
            object : PodLogInPort {
                override fun open(query: PodLogQuery): LogStream {
                    if (query.pod.value == "web-quiet") {
                        // follow 중인데 tail 을 보낸 뒤 조용해진 Pod: 스트림은 열린 채다
                        val input = PipedInputStream()
                        val output = PipedOutputStream(input)
                        output.write("quiet1\nquiet2\n".toByteArray())
                        output.flush()
                        return LogStream(input) {
                            output.close()
                            input.close()
                        }
                    }
                    if (query.pod.value != "web-1") throw PodNotFoundException()
                    val input = "line1\nline2\n".byteInputStream()
                    return LogStream(input) { input.close() }
                }
            }
    }

    private fun user(
        name: String,
        vararg groups: String,
    ) = oidcLogin().idToken { it.subject("sub-$name").claim("preferred_username", name).claim("groups", groups.toList()) }

    private val base = "/api/teams/team-a/apps/web/environments/alpha/runtime"

    @Test
    fun `viewer 는 런타임 상태를 보지만 로그는 403, 다른 팀은 404 다`() {
        val viewer = user("viewer-a", "tenant-team-a")
        mvc.get(base) { with(viewer) }.andExpect {
            status { isOk() }
            jsonPath("$.pods[0].name") { value("web-1") }
            jsonPath("$.events") { isArray() }
        }
        mvc.get("$base/pods/web-1/log") { with(viewer) }.andExpect {
            status { isForbidden() }
            jsonPath("$.code") { value("ACCESS_DENIED") }
        }
        mvc.get(base) { with(user("outsider", "tenant-team-b")) }.andExpect { jsonPath("$.code") { value("NOT_FOUND") } }
    }

    @Test
    fun `developer 는 로그를 SSE 로 받고, 없는 Pod 는 404, tail 범위 밖은 400 이다`() {
        val dev = user("dev", "tenant-team-a")
        val result = mvc.get("$base/pods/web-1/log") { with(dev) }.andReturn()
        val body = result.awaitSseEnd()
        body shouldContain "event:log"
        body shouldContain "\"lines\":[\"line1\",\"line2\"]"
        body shouldContain "\"reason\":\"COMPLETED\""
        mvc.get("$base/pods/nope/log") { with(dev) }.andExpect { jsonPath("$.code") { value("POD_NOT_FOUND") } }
        mvc
            .get("$base/pods/web-1/log") {
                with(dev)
                param("tail", "5000")
            }.andExpect { jsonPath("$.code") { value("INVALID_IDENTIFIER") } }
    }

    @Test
    fun `follow 중 조용해진 Pod 도 받은 줄을 바로 보낸다 (묶음 크기에 못 미쳐도)`() {
        val dev = user("dev", "tenant-team-a")
        val result = mvc.get("$base/pods/web-quiet/log") { with(dev) }.andReturn()
        val deadline = System.currentTimeMillis() + QUIET_WAIT_MILLIS
        while (!result.response.contentAsString.contains("quiet2") && System.currentTimeMillis() < deadline) Thread.sleep(POLL_MILLIS)
        result.response.contentAsString shouldContain "\"lines\":[\"quiet1\",\"quiet2\"]"
    }

    private companion object {
        const val QUIET_WAIT_MILLIS = 3_000L
        const val POLL_MILLIS = 50L
    }
}
