package io.telos.portal.delivery.adapter.cd.argocdOut

import com.github.tomakehurst.wiremock.WireMockServer
import com.github.tomakehurst.wiremock.client.WireMock.aResponse
import com.github.tomakehurst.wiremock.client.WireMock.get
import com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo
import com.github.tomakehurst.wiremock.core.WireMockConfiguration.options
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import io.telos.portal.delivery.adapter.support.ToolStubs
import io.telos.portal.delivery.application.port.outbound.cd.TenantProject
import io.telos.portal.delivery.domain.model.EnvironmentId
import io.telos.portal.delivery.domain.model.GitRepository
import io.telos.portal.delivery.domain.model.TenantId
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/** 테넌트 프로젝트 → 팀 GitOps 저장소·환경 (2026-11-24 실측 AppProject tenant-team-sample 모양) */
class ArgoCdTenantProjectAdapterTest {
    private val server = WireMockServer(options().dynamicPort())

    @BeforeEach
    fun start() = server.start()

    @AfterEach
    fun stop() = server.stop()

    private fun project(
        name: String,
        repos: String,
    ) = server.stubFor(
        get(urlPathEqualTo("/api/v1/projects/$name")).willReturn(
            aResponse().withBody(
                """{"spec":{"sourceRepos":[$repos],"destinations":[{"name":"alpha","namespace":"app-team-sample-*"}]}}""",
            ),
        ),
    )

    @Test
    fun `GitHub 저장소 하나와 대상 클러스터 이름을 주고, 프로젝트가 없거나 저장소가 하나가 아니면 null`() {
        project("tenant-team-sample", """"git@github.com:o/telos-gitops-team-sample.git","harbor.telos.internal/telos-charts"""")
        project("tenant-team-two", """"git@github.com:o/a.git","https://github.com/o/b"""")
        server.stubFor(get(urlPathEqualTo("/api/v1/projects/tenant-team-none")).willReturn(aResponse().withStatus(403)))
        val adapter = ArgoCdTenantProjectAdapter(ToolStubs.clients(server.baseUrl()))
        adapter.project(TenantId("team-sample")) shouldBe
            TenantProject(GitRepository("o", "telos-gitops-team-sample"), listOf(EnvironmentId("alpha")))
        adapter.project(TenantId("team-two")).shouldBeNull()
        adapter.project(TenantId("team-none")).shouldBeNull()
    }

    @Test
    fun `목록은 tenant- 프로젝트 중 형식이 맞고 GitHub 저장소가 하나인 것만 팀 ID 순으로 준다`() {
        server.stubFor(
            get(urlPathEqualTo("/api/v1/projects")).willReturn(
                aResponse().withBody(
                    """{"items":[
                      {"metadata":{"name":"tenant-team-z"},"spec":{"sourceRepos":["git@github.com:o/z.git"],"destinations":[{"name":"alpha"}]}},
                      {"metadata":{"name":"platform-mgmt"},"spec":{"sourceRepos":["git@github.com:o/p.git"]}},
                      {"metadata":{"name":"tenant-Bad_Name"},"spec":{"sourceRepos":["git@github.com:o/b.git"]}},
                      {"metadata":{"name":"tenant-team-two"},"spec":{"sourceRepos":["git@github.com:o/a.git","git@github.com:o/b.git"]}},
                      {"metadata":{"name":"tenant-team-a"},"spec":{"sourceRepos":["git@github.com:o/a.git"]}}]}""",
                ),
            ),
        )
        val all = ArgoCdTenantProjectAdapter(ToolStubs.clients(server.baseUrl())).projects()
        all.keys.toList() shouldBe listOf(TenantId("team-a"), TenantId("team-z"))
        all.getValue(TenantId("team-z")) shouldBe TenantProject(GitRepository("o", "z"), listOf(EnvironmentId("alpha")))
        all.getValue(TenantId("team-a")).environments shouldBe emptyList()
    }
}
