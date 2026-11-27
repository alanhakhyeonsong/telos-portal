package io.telos.portal.delivery.adapter.catalog.githubOut

import com.github.tomakehurst.wiremock.WireMockServer
import com.github.tomakehurst.wiremock.client.WireMock.aResponse
import com.github.tomakehurst.wiremock.client.WireMock.anyRequestedFor
import com.github.tomakehurst.wiremock.client.WireMock.anyUrl
import com.github.tomakehurst.wiremock.client.WireMock.delete
import com.github.tomakehurst.wiremock.client.WireMock.deleteRequestedFor
import com.github.tomakehurst.wiremock.client.WireMock.equalToJson
import com.github.tomakehurst.wiremock.client.WireMock.get
import com.github.tomakehurst.wiremock.client.WireMock.post
import com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor
import com.github.tomakehurst.wiremock.client.WireMock.putRequestedFor
import com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo
import com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo
import com.github.tomakehurst.wiremock.core.WireMockConfiguration.options
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import io.telos.portal.common.http.ToolApiException
import io.telos.portal.delivery.adapter.support.ToolStubs
import io.telos.portal.delivery.application.port.outbound.catalog.CatalogProposal
import io.telos.portal.delivery.application.port.outbound.catalog.CatalogTenant
import io.telos.portal.delivery.application.service.support.TenantRegistrationSettings
import io.telos.portal.delivery.domain.model.BuildQuota
import io.telos.portal.delivery.domain.model.EnvironmentId
import io.telos.portal.delivery.domain.model.GitRepository
import io.telos.portal.delivery.domain.model.QuotaPreset
import io.telos.portal.delivery.domain.model.TenantId
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/**
 * 플랫폼 카탈로그 어댑터 (ADR 0032). 쓰기 경계(등록 브랜치만, 두 경로만, main 직접 커밋·병합 없음)와 읽기 모양을 고정한다.
 * 등록 PR 을 여는 쓰기 경로(커밋 → 브랜치 → PR)는 2026-11-28 실측이고, 브랜치 지우기는 문서 기준이다(라이브 미검증)
 */
class GitHubPlatformCatalogAdapterTest {
    private val server = WireMockServer(options().dynamicPort())
    private val repoPath = "/repos/o/telos-gitops"
    private val branch = "portal/register-tenant-team-order"
    private val files =
        mapOf(
            "tenants/team-order.yaml" to "id: team-order\n",
            "iam/bindings/team-order.yaml" to "kind: PolicyBinding\n",
        )
    private lateinit var adapter: GitHubPlatformCatalogAdapter

    @BeforeEach
    fun start() {
        server.start()
        server.stubFor(get(urlPathEqualTo("$repoPath/installation")).willReturn(aResponse().withBody("""{"id":77}""")))
        server.stubFor(
            post(urlPathEqualTo("/app/installations/77/access_tokens"))
                .willReturn(aResponse().withStatus(201).withBody("""{"token":"ghs_x","expires_at":"2099-01-01T00:00:00Z"}""")),
        )
        adapter = GitHubPlatformCatalogAdapter(ToolStubs.clients(server.baseUrl()), settings())
    }

    @AfterEach
    fun stop() = server.stop()

    private fun settings() =
        TenantRegistrationSettings(
            GitRepository("o", "telos-gitops"),
            "telos-portal-nhncloud",
            null,
            listOf(QuotaPreset("small", BuildQuota("2", "2", "3Gi", "5Gi"))),
            listOf(EnvironmentId("alpha-kr1")),
        )

    private fun stubWriteFlow(pullStatus: Int) {
        server.stubFor(
            get(urlEqualTo("$repoPath/git/ref/heads/main"))
                .willReturn(aResponse().withBody("""{"ref":"refs/heads/main","object":{"sha":"base1","type":"commit"}}""")),
        )
        server.stubFor(
            get(urlEqualTo("$repoPath/git/commits/base1")).willReturn(aResponse().withBody("""{"sha":"base1","tree":{"sha":"t0"}}""")),
        )
        server.stubFor(post(urlEqualTo("$repoPath/git/trees")).willReturn(aResponse().withStatus(201).withBody("""{"sha":"t1"}""")))
        server.stubFor(post(urlEqualTo("$repoPath/git/commits")).willReturn(aResponse().withStatus(201).withBody("""{"sha":"c1"}""")))
        server.stubFor(
            post(urlEqualTo("$repoPath/git/refs"))
                .withRequestBody(equalToJson("""{"ref":"refs/heads/$branch","sha":"c1"}"""))
                .willReturn(aResponse().withStatus(201).withBody("{}")),
        )
        server.stubFor(
            post(urlEqualTo("$repoPath/pulls"))
                .withRequestBody(equalToJson("""{"title":"t","head":"$branch","base":"main","body":"b"}"""))
                .willReturn(
                    aResponse().withStatus(pullStatus).withBody("""{"number":12,"html_url":"https://github.com/o/telos-gitops/pull/12"}"""),
                ),
        )
        server.stubFor(delete(urlEqualTo("$repoPath/git/refs/heads/$branch")).willReturn(aResponse().withStatus(204)))
    }

    @Test
    fun `등록 PR 은 main 위 커밋 하나를 등록 브랜치가 가리키고 main 으로 PR 을 연다 (main 에 쓰지 않는다)`() {
        stubWriteFlow(201)
        adapter.propose(branch, files, "t", "b") shouldBe
            CatalogProposal(12, "https://github.com/o/telos-gitops/pull/12", branch, open = true, merged = false)
        // 커밋 하나에 두 파일, 부모는 main head
        server.verify(
            postRequestedFor(
                urlEqualTo("$repoPath/git/commits"),
            ).withRequestBody(equalToJson("""{"message":"t\n\nb","tree":"t1","parents":["base1"]}""")),
        )
        server.verify(
            postRequestedFor(urlEqualTo("$repoPath/git/trees")).withRequestBody(
                equalToJson(
                    """{"base_tree":"t0","tree":[
                        {"path":"tenants/team-order.yaml","mode":"100644","type":"blob","content":"id: team-order\n"},
                        {"path":"iam/bindings/team-order.yaml","mode":"100644","type":"blob","content":"kind: PolicyBinding\n"}]}""",
                ),
            ),
        )
        // main ref 를 바꾸거나 contents API 로 직접 커밋하거나 병합하지 않는다
        server.verify(0, postRequestedFor(urlEqualTo("$repoPath/git/refs/heads/main")))
        server.verify(0, putRequestedFor(anyUrl()))
        server.verify(0, deleteRequestedFor(anyUrl()))
    }

    @Test
    fun `PR 을 만들지 못하면 만든 브랜치를 지우고 원래 실패를 알린다`() {
        stubWriteFlow(500)
        val e = shouldThrow<ToolApiException> { adapter.propose(branch, files, "t", "b") }
        e.status shouldBe 500
        server.verify(1, deleteRequestedFor(urlEqualTo("$repoPath/git/refs/heads/$branch")))
    }

    @Test
    fun `등록 브랜치가 아니거나 허용 목록 밖 경로면 GitHub 를 부르지 않고 거부한다`() {
        listOf(
            "main",
            "portal/other",
            "portal/register-tenant-",
            "portal/register-tenant-Team",
            "portal/register-tenant-a/../main",
            "feature/x",
        ).forEach { bad ->
            shouldThrow<IllegalArgumentException> { adapter.propose(bad, files, "t", "b") }
            shouldThrow<IllegalArgumentException> { adapter.deleteBranch(bad) }
        }
        listOf(
            mapOf("tenants/team-order.yaml" to "x", "iam/roles/team-admin.yaml" to "x"),
            mapOf("tenants/team-other.yaml" to "x"),
            mapOf("iam/bindings/platform.yaml" to "x"),
            mapOf("charts/x/values.yaml" to "x"),
            emptyMap(),
        ).forEach { bad -> shouldThrow<IllegalArgumentException> { adapter.propose(branch, bad, "t", "b") } }
        server.verify(0, anyRequestedFor(anyUrl()))
    }

    @Test
    fun `포털 App 이 카탈로그 저장소에 없으면 accessible 은 false 이고 읽기는 404 도구 실패다`() {
        server.stubFor(get(urlPathEqualTo("$repoPath/installation")).willReturn(aResponse().withStatus(404)))
        adapter.accessible() shouldBe false
        shouldThrow<ToolApiException> { adapter.tenantIds() }.status shouldBe 404
    }

    @Test
    fun `main 의 테넌트 파일 이름·내용, 바인딩의 team-admin, 등록 여부를 읽는다`() {
        server.stubFor(
            get(urlEqualTo("$repoPath/contents/tenants?ref=main")).willReturn(
                aResponse().withBody(
                    """[{"name":"platform.yaml","type":"file"},{"name":"team-sample.yaml","type":"file"},{"name":"Bad_Name.yaml","type":"file"},
                        {"name":"README.md","type":"file"}]""",
                ),
            ),
        )
        server.stubFor(
            get(urlEqualTo("$repoPath/contents/tenants/team-sample.yaml?ref=main")).willReturn(
                aResponse().withBody(
                    "id: team-sample\ndisplayName: 샘플\nbuild:\n  quota: {pods: \"2\"}\ngitopsRepo: git@github.com:o/telos-gitops-team-sample.git\n",
                ),
            ),
        )
        server.stubFor(
            get(urlEqualTo("$repoPath/contents/tenants/platform.yaml?ref=main"))
                .willReturn(aResponse().withBody("id: platform\ndeploy:\n  targetClusters: [mgmt, mgmt-kr1]\n")),
        )
        server.stubFor(
            get(urlEqualTo("$repoPath/contents/iam/bindings/team-order.yaml?ref=portal%2Fregister-tenant-team-order"))
                .willReturn(
                    aResponse().withBody(
                        """
                        apiVersion: iam.telos.io/v1
                        kind: PolicyBinding
                        bindings:
                          - role: viewer
                            subjects: [{ kind: Group, name: tenant-team-order }]
                          - role: team-admin
                            subjects: [{ kind: User, name: kim }, { kind: Group, name: g }, { kind: User, name: lee }]
                        """.trimIndent(),
                    ),
                ),
        )
        server.stubFor(get(urlEqualTo("$repoPath/contents/tenants/team-order.yaml?ref=main")).willReturn(aResponse().withStatus(404)))
        server.stubFor(get(urlEqualTo("$repoPath/contents/iam/bindings/team-order.yaml?ref=main")).willReturn(aResponse().withStatus(404)))
        server.stubFor(
            get(urlEqualTo("$repoPath/contents/iam/bindings/team-x.yaml?ref=main")).willReturn(aResponse().withBody("""{"sha":"b1"}""")),
        )
        server.stubFor(get(urlEqualTo("$repoPath/contents/tenants/team-x.yaml?ref=main")).willReturn(aResponse().withStatus(404)))

        adapter.tenantIds() shouldContainExactly listOf(TenantId("platform"), TenantId("team-sample"))
        adapter.tenant(TenantId("team-sample"), null) shouldBe
            CatalogTenant(TenantId("team-sample"), GitRepository("o", "telos-gitops-team-sample"), null)
        adapter.tenant(TenantId("platform"), null) shouldBe CatalogTenant(TenantId("platform"), null, listOf("mgmt", "mgmt-kr1"))
        adapter.tenant(TenantId("team-order"), null).shouldBeNull()
        adapter.teamAdmins(TenantId("team-order"), branch) shouldContainExactly listOf("kim", "lee")
        adapter.registered(TenantId("team-order")) shouldBe false
        // 바인딩 파일만 있어도 등록된 것으로 본다(덮어쓰지 않는다)
        adapter.registered(TenantId("team-x")) shouldBe true
    }

    @Test
    fun `열린 PR 중 등록 브랜치만 고르고, 브랜치의 최근 PR 상태를 읽는다`() {
        server.stubFor(
            get(urlEqualTo("$repoPath/pulls?state=open&base=main&per_page=100")).willReturn(
                aResponse().withBody(
                    """[{"number":12,"html_url":"https://github.com/o/telos-gitops/pull/12","state":"open","merged_at":null,"head":{"ref":"$branch"}},
                        {"number":9,"html_url":"https://github.com/o/telos-gitops/pull/9","state":"open","merged_at":null,"head":{"ref":"fix/chart"}}]""",
                ),
            ),
        )
        server.stubFor(
            get(urlEqualTo("$repoPath/pulls?head=o%3Aportal%2Fregister-tenant-team-order&state=all&per_page=10")).willReturn(
                aResponse().withBody(
                    """[{"number":12,"html_url":"https://github.com/o/telos-gitops/pull/12","state":"closed","merged_at":"2026-11-28T01:00:00Z",
                         "head":{"ref":"$branch"}}]""",
                ),
            ),
        )
        adapter.openProposals("portal/register-tenant-") shouldContainExactly
            listOf(CatalogProposal(12, "https://github.com/o/telos-gitops/pull/12", branch, open = true, merged = false))
        adapter.latestProposal(branch) shouldBe
            CatalogProposal(12, "https://github.com/o/telos-gitops/pull/12", branch, open = false, merged = true)
    }
}
