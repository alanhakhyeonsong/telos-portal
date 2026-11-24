package io.telos.portal.delivery.adapter.ci.jenkinsOut

import com.github.tomakehurst.wiremock.WireMockServer
import com.github.tomakehurst.wiremock.client.WireMock.aResponse
import com.github.tomakehurst.wiremock.client.WireMock.equalTo
import com.github.tomakehurst.wiremock.client.WireMock.get
import com.github.tomakehurst.wiremock.client.WireMock.post
import com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo
import com.github.tomakehurst.wiremock.core.WireMockConfiguration.options
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import io.telos.portal.delivery.adapter.support.ToolStubs
import io.telos.portal.delivery.application.port.outbound.ci.CiQueueState
import io.telos.portal.delivery.domain.model.AppName
import io.telos.portal.delivery.domain.model.TenantId
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/** Jenkins 실행·중단은 실행 계정, 큐·로그는 조회 계정 (2026-11-24 실측 응답 모양) */
class JenkinsCiControlAdapterTest {
    private val server = WireMockServer(options().dynamicPort())
    private lateinit var adapter: JenkinsCiControlAdapter
    private val tenant = TenantId("team-sample")
    private val app = AppName("sample-app")
    private val job = "/job/team-sample/job/sample-app/job/main"

    @BeforeEach
    fun start() {
        server.start()
        adapter = JenkinsCiControlAdapter(ToolStubs.clients(server.baseUrl()), ToolStubs.props(server.baseUrl()))
    }

    @AfterEach
    fun stop() = server.stop()

    @Test
    fun `실행과 중단은 실행 계정 토큰으로 부른다`() {
        server.stubFor(
            post(urlPathEqualTo("$job/buildWithParameters"))
                .withHeader("Authorization", equalTo("Bearer ci-run-token"))
                .willReturn(aResponse().withStatus(201).withHeader("Location", "http://jenkins/queue/item/82/")),
        )
        server.stubFor(
            post(
                urlPathEqualTo("$job/9/stop"),
            ).withHeader("Authorization", equalTo("Bearer ci-run-token")).willReturn(aResponse().withStatus(302)),
        )
        adapter.run(tenant, app) shouldBe 82
        adapter.cancel(tenant, app, 9) shouldBe true
    }

    @Test
    fun `다른 Job 의 큐 항목은 보이지 않는다`() {
        server.stubFor(
            get(urlPathEqualTo("/queue/item/82/api/json"))
                .willReturn(
                    aResponse().withBody("""{"id":82,"cancelled":false,"task":{"url":"http://jenkins$job/"},"executable":{"number":9}}"""),
                ),
        )
        server.stubFor(
            get(urlPathEqualTo("/queue/item/83/api/json"))
                .willReturn(
                    aResponse().withBody(
                        """{"id":83,"cancelled":false,"task":{"url":"http://jenkins/job/team-other/job/sample-app/job/main/"}}""",
                    ),
                ),
        )
        adapter.queue(tenant, app, 82) shouldBe CiQueueState(false, 9)
        adapter.queue(tenant, app, 83).shouldBeNull()
    }

    @Test
    fun `로그의 Jenkins 주석은 뺀다`() {
        server.stubFor(
            get(urlPathEqualTo("$job/42/logText/progressiveText"))
                .willReturn(
                    aResponse()
                        .withHeader(
                            "X-Text-Size",
                            "120",
                        ).withBody("Started by user \u001B[8mha:////4Eqw4N4mmCYV+3d==\u001B[0mJenkins Admin\n"),
                ),
        )
        val chunk = adapter.log(tenant, app, 42, 0)!!
        chunk.text shouldBe "Started by user Jenkins Admin\n"
        chunk.next shouldBe 120
        chunk.more shouldBe false
    }
}
