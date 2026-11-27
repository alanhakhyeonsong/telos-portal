package io.telos.portal.delivery.adapter.cd.argocdOut

import com.github.tomakehurst.wiremock.WireMockServer
import com.github.tomakehurst.wiremock.client.WireMock.aResponse
import com.github.tomakehurst.wiremock.client.WireMock.get
import com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo
import com.github.tomakehurst.wiremock.core.WireMockConfiguration.options
import io.kotest.matchers.shouldBe
import io.telos.portal.delivery.adapter.support.ToolStubs
import io.telos.portal.delivery.application.port.outbound.cd.BuildAreaState
import io.telos.portal.delivery.domain.model.TenantId
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/** 빌드 영역 = Application build-<id> (Application 응답 모양은 2026-11-24 실측과 같다, build-<id> 조회는 2026-11-28 실측) */
class ArgoCdBuildAreaAdapterTest {
    private val server = WireMockServer(options().dynamicPort())

    @BeforeEach
    fun start() = server.start()

    @AfterEach
    fun stop() = server.stop()

    private fun app(
        name: String,
        sync: String,
        health: String,
    ) = server.stubFor(
        get(urlPathEqualTo("/api/v1/applications/$name")).willReturn(
            aResponse().withBody(
                """{"metadata":{"name":"$name"},"spec":{"source":{"repoURL":"git@github.com:o/telos-gitops.git"}},
                   "status":{"sync":{"status":"$sync","revision":"abc"},"health":{"status":"$health"}}}""",
            ),
        ),
    )

    @Test
    fun `Synced·Healthy 면 READY, 그 밖은 PROGRESSING, 없거나 권한 밖이면 MISSING`() {
        app("build-team-a", "Synced", "Healthy")
        app("build-team-b", "OutOfSync", "Healthy")
        app("build-team-c", "Synced", "Progressing")
        server.stubFor(get(urlPathEqualTo("/api/v1/applications/build-team-x")).willReturn(aResponse().withStatus(403)))
        val adapter = ArgoCdBuildAreaAdapter(ToolStubs.clients(server.baseUrl()))
        adapter.buildArea(TenantId("team-a")) shouldBe BuildAreaState.READY
        adapter.buildArea(TenantId("team-b")) shouldBe BuildAreaState.PROGRESSING
        adapter.buildArea(TenantId("team-c")) shouldBe BuildAreaState.PROGRESSING
        adapter.buildArea(TenantId("team-x")) shouldBe BuildAreaState.MISSING
    }
}
