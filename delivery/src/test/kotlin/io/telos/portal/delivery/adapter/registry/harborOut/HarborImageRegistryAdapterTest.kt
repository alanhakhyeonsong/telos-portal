package io.telos.portal.delivery.adapter.registry.harborOut

import com.github.tomakehurst.wiremock.WireMockServer
import com.github.tomakehurst.wiremock.client.WireMock.aResponse
import com.github.tomakehurst.wiremock.client.WireMock.equalTo
import com.github.tomakehurst.wiremock.client.WireMock.get
import com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor
import com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo
import com.github.tomakehurst.wiremock.core.WireMockConfiguration.options
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import io.telos.portal.delivery.adapter.support.ToolStubs
import io.telos.portal.delivery.domain.model.AppName
import io.telos.portal.delivery.domain.model.TenantId
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.time.Instant

/** Harbor 아티팩트 → 이미지 (2026-11-24 실측 응답 모양, 스캔 요약은 문서 모양) */
class HarborImageRegistryAdapterTest {
    private val server = WireMockServer(options().dynamicPort())
    private val repo = "/api/v2.0/projects/team-sample/repositories/sample-app/artifacts"
    private val signed = "2774d81b815e55cee13a0fc40b5af45c87dca0afb362544b7c7c3ea56450d4c6"
    private val other = "ab30c65d2aceb2de52d8a9824e4e3525d9fe79baeaa4b6965fbab1b6d07e68dc"

    @BeforeEach
    fun start() = server.start()

    @AfterEach
    fun stop() = server.stop()

    @Test
    fun `SBOM attestation 은 목록에서 빼고 이미지 표시로 바꾸며, 서명은 accessory 로 안다`() {
        server.stubFor(
            get(urlPathEqualTo(repo))
                .withQueryParam("page", equalTo("1"))
                .withQueryParam("page_size", equalTo("3"))
                .withHeader("X-Is-Resource-Name", equalTo("true"))
                .willReturn(aResponse().withHeader("Link", "</api/v2.0/...&page=2>; rel=\"next\"").withBody(pageBody)),
        )
        server.stubFor(get(urlPathEqualTo("$repo/sha256-$other.att")).willReturn(aResponse().withStatus(404)))
        val result =
            HarborImageRegistryAdapter(
                ToolStubs.clients(server.baseUrl()),
            ).images(TenantId("team-sample"), AppName("sample-app"), 1, 3)!!
        result.hasNext shouldBe true
        result.items.map { it.digest.value } shouldBe listOf("sha256:$signed", "sha256:$other")
        val first = result.items[0]
        first.tags shouldBe listOf("alpha-main-20261123131453", "main-20261123131032-073cde9")
        first.signed shouldBe true
        first.sbom shouldBe true
        first.pushedAt shouldBe Instant.parse("2026-11-23T13:14:38.642Z")
        first.vulnerabilities.shouldBeNull()
        result.items[1].signed shouldBe false
        result.items[1].sbom shouldBe false
        result.items[1].vulnerabilities!!.critical shouldBe 1
        result.items[1].vulnerabilities!!.total shouldBe 7
        server.verify(0, getRequestedFor(urlPathEqualTo("$repo/sha256-$signed.att")))
    }

    @Test
    fun `저장소가 없으면(빌드 전) null`() {
        server.stubFor(
            get(urlPathEqualTo("/api/v2.0/projects/team-sample/repositories/nope/artifacts")).willReturn(aResponse().withStatus(404)),
        )
        HarborImageRegistryAdapter(
            ToolStubs.clients(server.baseUrl()),
        ).images(TenantId("team-sample"), AppName("nope"), 1, 3).shouldBeNull()
    }

    private val pageBody =
        """
        [
         {"digest":"sha256:bee5eaa8a969b0bbe2cddd59dadd2243d7df958ab6df286dadd3d9d7831e71be","type":"IMAGE","media_type":"application/vnd.oci.image.config.v1+json",
          "push_time":"2026-11-23T13:14:48.030Z","size":523759,"tags":[{"name":"sha256-$signed.att"}],"accessories":null,"scan_overview":{}},
         {"digest":"sha256:$signed","type":"IMAGE","media_type":"application/vnd.oci.image.index.v1+json",
          "push_time":"2026-11-23T13:14:38.642Z","size":272451464,"tags":[{"name":"alpha-main-20261123131453"},{"name":"main-20261123131032-073cde9"}],
          "accessories":[{"type":"signature.cosign","digest":"sha256:2d32c3978da5"}]},
         {"digest":"sha256:$other","type":"IMAGE","media_type":"application/vnd.oci.image.index.v1+json",
          "push_time":"2026-11-23T13:05:36.139Z","size":1,"tags":[{"name":"alpha-main-20261123130540"}],"accessories":[],
          "scan_overview":{"application/vnd.security.vulnerability.report; version=1.1":{"scan_status":"Success","severity":"Critical",
            "summary":{"total":7,"fixable":3,"summary":{"Critical":1,"High":2,"Medium":4}}}}}
        ]
        """.trimIndent()
}
