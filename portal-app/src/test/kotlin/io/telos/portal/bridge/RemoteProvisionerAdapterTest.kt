package io.telos.portal.bridge

import com.github.tomakehurst.wiremock.WireMockServer
import com.github.tomakehurst.wiremock.client.WireMock.aResponse
import com.github.tomakehurst.wiremock.client.WireMock.post
import com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor
import com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo
import com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo
import com.github.tomakehurst.wiremock.core.WireMockConfiguration.options
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import io.telos.portal.authz.adapter.common.web.AccessGuard
import io.telos.portal.provisioner.domain.exception.InvalidIdentifierException
import io.telos.portal.provisioner.domain.exception.ProvisionerUnavailableException
import io.telos.portal.provisioner.domain.model.ReconcileTarget
import io.telos.portal.provisioner.domain.model.TenantId
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.springframework.beans.factory.support.StaticListableBeanFactory
import java.nio.file.Files
import java.nio.file.Path
import java.time.Duration

/** 원격 어댑터 단위 계약: 연결 실패·토큰 파일 없음은 503, 같은 실행 프로비저너와 함께 켜면 기동 실패, 전체 대조 보고서 읽기 */
class RemoteProvisionerAdapterTest {
    private val server = WireMockServer(options().dynamicPort())

    @TempDir
    lateinit var dir: Path
    private lateinit var token: Path

    @BeforeEach
    fun start() {
        server.start()
        token = dir.resolve("token").also { Files.writeString(it, "t") }
    }

    @AfterEach
    fun stop() = server.stop()

    private fun adapter(
        url: String = server.baseUrl(),
        tokenFile: Path = token,
        local: String = "",
    ) = RemoteProvisionerAdapter(
        url,
        tokenFile.toString(),
        Duration.ofSeconds(5),
        local,
        StaticListableBeanFactory().getBeanProvider(AccessGuard::class.java),
    )

    @Test
    fun `같은 실행에 프로비저너가 있거나 주소 형식이 틀리면 만들지 않는다`() {
        shouldThrow<IllegalArgumentException> { adapter(local = "http://127.0.0.1:8200") }
        shouldThrow<IllegalArgumentException> { adapter(url = "http://a/b?c") }
    }

    @Test
    fun `원격이 닿지 않거나 토큰 파일이 없으면 503 이다`() {
        shouldThrow<ProvisionerUnavailableException> { adapter(tokenFile = dir.resolve("none")).reconcile(TenantId("team-a"), true) }
        val down = adapter().also { server.stop() }
        shouldThrow<ProvisionerUnavailableException> { down.reconcile(TenantId("team-a"), true) }
    }

    @Test
    fun `전체 대조 보고서를 읽고, 요청자가 없으면 그 헤더를 싣지 않는다`() {
        server.stubFor(
            post(urlPathEqualTo("/internal/provisioner/all")).willReturn(
                aResponse().withStatus(422).withBody(
                    """{"dryRun":true,"failures":1,"reports":[
                       {"target":"team-a","dryRun":true,"changed":false,"steps":[{"step":"IDENTITY","outcome":"UNCHANGED","detail":null}],"failure":null},
                       {"target":"team-a/web","dryRun":true,"changed":false,"steps":[],
                        "failure":{"step":"CI_PIPELINE","code":"CI_ENGINE_NOT_READY","message":"m"}}]}""",
                ),
            ),
        )
        val report = adapter().reconcileAll(true)
        report.dryRun shouldBe true
        report.reports.map { it.target } shouldBe
            listOf(
                ReconcileTarget.Tenant(TenantId("team-a")),
                ReconcileTarget.App(
                    TenantId("team-a"),
                    io.telos.portal.provisioner.domain.model
                        .AppName("web"),
                ),
            )
        report.failures.size shouldBe 1
        server
            .findAll(
                postRequestedFor(urlEqualTo("/internal/provisioner/all?dryRun=true")),
            )[0]
            .containsHeader("X-Telos-Requested-By") shouldBe
            false
    }

    @Test
    fun `원격의 식별자 오류는 400 그대로다`() {
        server.stubFor(
            post(urlPathEqualTo("/internal/provisioner/tenants/team-a"))
                .willReturn(aResponse().withStatus(400).withBody("""{"code":"INVALID_IDENTIFIER","detail":"형식"}""")),
        )
        shouldThrow<InvalidIdentifierException> { adapter().reconcile(TenantId("team-a"), true) }.message shouldBe "형식"
    }
}
