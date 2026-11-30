package io.telos.portal.delivery.adapter.cd.argocdOut

import com.github.tomakehurst.wiremock.WireMockServer
import com.github.tomakehurst.wiremock.client.WireMock.aResponse
import com.github.tomakehurst.wiremock.client.WireMock.equalTo
import com.github.tomakehurst.wiremock.client.WireMock.get
import com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor
import com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo
import com.github.tomakehurst.wiremock.core.WireMockConfiguration.options
import io.kotest.matchers.shouldBe
import io.telos.portal.delivery.adapter.support.ToolStubs
import io.telos.portal.delivery.domain.model.AppName
import io.telos.portal.delivery.domain.model.DeliveryScope
import io.telos.portal.delivery.domain.model.EnvironmentId
import io.telos.portal.delivery.domain.model.TenantId
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/** 전략 커밋 뒤 hard refresh: 라벨 선택자로 Application 이름을 찾아 조회 계정으로 GET ?refresh=hard (ADR 0035) */
class ArgoCdAppRefreshAdapterTest {
    private val server = WireMockServer(options().dynamicPort())
    private val scope = DeliveryScope(TenantId("team-sample"), AppName("web"), EnvironmentId("alpha"))
    private val selector = "telos.io/tenant=team-sample,telos.io/app=web,telos.io/cluster-id=alpha"

    @BeforeEach
    fun start() = server.start()

    @AfterEach
    fun stop() = server.stop()

    @Test
    fun `범위의 Application 을 찾아 조회 토큰으로 hard refresh 한다`() {
        server.stubFor(
            get(urlPathEqualTo("/api/v1/applications"))
                .withQueryParam("selector", equalTo(selector))
                .willReturn(aResponse().withBody("""{"items":[{"metadata":{"name":"team-sample-web-alpha","labels":{}}}]}""")),
        )
        server.stubFor(get(urlPathEqualTo("/api/v1/applications/team-sample-web-alpha")).willReturn(aResponse().withBody("{}")))
        ArgoCdAppRefreshAdapter(ToolStubs.clients(server.baseUrl())).hardRefresh(scope) shouldBe true
        server.verify(
            getRequestedFor(urlPathEqualTo("/api/v1/applications/team-sample-web-alpha"))
                .withHeader("Authorization", equalTo("Bearer cd-token"))
                .withQueryParam("refresh", equalTo("hard")),
        )
    }

    @Test
    fun `Application 이 없으면 refresh 를 보내지 않고 false, 권한 밖(403)이면 false 다`() {
        server.stubFor(get(urlPathEqualTo("/api/v1/applications")).willReturn(aResponse().withBody("""{"items":null}""")))
        val adapter = ArgoCdAppRefreshAdapter(ToolStubs.clients(server.baseUrl()))
        adapter.hardRefresh(scope) shouldBe false
        server.verify(0, getRequestedFor(urlPathEqualTo("/api/v1/applications/team-sample-web-alpha")))

        server.stubFor(
            get(urlPathEqualTo("/api/v1/applications"))
                .willReturn(aResponse().withBody("""{"items":[{"metadata":{"name":"team-sample-web-alpha","labels":{}}}]}""")),
        )
        server.stubFor(get(urlPathEqualTo("/api/v1/applications/team-sample-web-alpha")).willReturn(aResponse().withStatus(403)))
        adapter.hardRefresh(scope) shouldBe false
    }
}
