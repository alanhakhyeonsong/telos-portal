package io.telos.portal.common.openbao

import com.github.tomakehurst.wiremock.WireMockServer
import com.github.tomakehurst.wiremock.client.WireMock.aResponse
import com.github.tomakehurst.wiremock.client.WireMock.equalTo
import com.github.tomakehurst.wiremock.client.WireMock.equalToJson
import com.github.tomakehurst.wiremock.client.WireMock.get
import com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor
import com.github.tomakehurst.wiremock.client.WireMock.post
import com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor
import com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo
import com.github.tomakehurst.wiremock.core.WireMockConfiguration.options
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import io.telos.portal.common.http.ToolApiException
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset

/**
 * 클러스터 안 프로비저너의 OpenBao 신원 (계획 provisioner-in-cluster PI-D2): projected SA 토큰으로 JWT 로그인,
 * TTL 2/3 에서 갱신, 갱신이 처음 TTL 을 못 채우면(최대 TTL) 같은 파일을 다시 읽어 로그인. 응답 모양은 OpenBao 2.7 auth 블록이다
 */
class OpenBaoTokenRenewalTest {
    private val server = WireMockServer(options().dynamicPort())
    private val clock = MutableClock(Instant.parse("2026-11-28T00:00:00Z"))

    @TempDir
    lateinit var dir: Path
    private lateinit var tokenFile: Path
    private lateinit var client: OpenBaoClient

    @BeforeEach
    fun start() {
        server.start()
        tokenFile = dir.resolve("token")
        Files.writeString(tokenFile, "jwt-1\n")
        client = OpenBaoClient(server.baseUrl(), clock = clock)
        stubLogin("jwt-1", "tok-1")
        server.stubFor(
            get("/v1/kv/data/platform/provisioner/identity")
                .willReturn(aResponse().withBody("""{"data":{"data":{"clientId":"c"}}}""")),
        )
    }

    @AfterEach
    fun stop() = server.stop()

    private fun stubLogin(
        jwt: String,
        token: String,
    ) = server.stubFor(
        post("/v1/auth/jwt-telos-mgmt-kr1/login")
            .withRequestBody(equalToJson("""{"role":"telos-provisioner","jwt":"$jwt"}"""))
            .willReturn(aResponse().withBody("""{"auth":{"client_token":"$token","lease_duration":600,"renewable":true}}""")),
    )

    private fun stubRenew(
        token: String,
        leaseSeconds: Int,
        status: Int = 200,
    ) = server.stubFor(
        post("/v1/auth/token/renew-self")
            .withHeader("X-Vault-Token", equalTo(token))
            .willReturn(
                aResponse()
                    .withStatus(status)
                    .withBody("""{"auth":{"client_token":"$token","lease_duration":$leaseSeconds,"renewable":true}}"""),
            ),
    )

    private fun login() = client.loginWithJwt("jwt-telos-mgmt-kr1", "telos-provisioner", tokenFile)

    private fun read() = client.kvRead("platform/provisioner/identity")

    private fun kvReadsWith(token: String) =
        server
            .findAll(
                getRequestedFor(urlEqualTo("/v1/kv/data/platform/provisioner/identity")).withHeader("X-Vault-Token", equalTo(token)),
            ).size

    @Test
    fun `projected 토큰으로 JWT 로그인하고 그 토큰으로 KV 를 읽는다`() {
        login()
        client.loggedIn shouldBe true
        read() shouldBe mapOf("clientId" to "c")
        kvReadsWith("tok-1") shouldBe 1
    }

    @Test
    fun `TTL 2분의 1 에서는 갱신하지 않고 2분의 3 이 지나면 갱신한다`() {
        stubRenew("tok-1", 600)
        login()
        clock.advance(Duration.ofSeconds(300))
        read()
        server.findAll(postRequestedFor(urlEqualTo("/v1/auth/token/renew-self"))).size shouldBe 0
        clock.advance(Duration.ofSeconds(101))
        read()
        server.findAll(postRequestedFor(urlEqualTo("/v1/auth/token/renew-self"))).size shouldBe 1
        kvReadsWith("tok-1") shouldBe 2
        // 갱신한 시점부터 다시 2/3 을 센다
        clock.advance(Duration.ofSeconds(300))
        read()
        server.findAll(postRequestedFor(urlEqualTo("/v1/auth/token/renew-self"))).size shouldBe 1
    }

    @Test
    fun `갱신이 처음 TTL 을 못 채우면(최대 TTL) 토큰 파일을 다시 읽어 로그인한다`() {
        stubRenew("tok-1", 120)
        login()
        // kubelet 이 projected 토큰을 회전했다
        Files.writeString(tokenFile, "jwt-2")
        stubLogin("jwt-2", "tok-2")
        clock.advance(Duration.ofSeconds(401))
        read()
        kvReadsWith("tok-2") shouldBe 1
        server.findAll(postRequestedFor(urlEqualTo("/v1/auth/jwt-telos-mgmt-kr1/login"))).size shouldBe 2
    }

    @Test
    fun `갱신이 실패하면(만료·폐기) 다시 로그인한다`() {
        stubRenew("tok-1", 0, status = 403)
        login()
        stubLogin("jwt-1", "tok-3")
        clock.advance(Duration.ofSeconds(700))
        read()
        kvReadsWith("tok-3") shouldBe 1
    }

    @Test
    fun `토큰 파일이 비었거나 로그인이 거부되면 로그인 실패다`() {
        Files.writeString(tokenFile, " ")
        shouldThrow<IllegalStateException> { login() }
        Files.writeString(tokenFile, "unknown")
        server.stubFor(
            post("/v1/auth/jwt-telos-mgmt-kr1/login")
                .withRequestBody(equalToJson("""{"role":"telos-provisioner","jwt":"unknown"}"""))
                .willReturn(aResponse().withStatus(400)),
        )
        shouldThrow<ToolApiException> { login() }.status shouldBe 400
        client.loggedIn shouldBe false
    }

    @Test
    fun `마운트·역할 이름이 형식 밖이면 호출하지 않는다`() {
        shouldThrow<IllegalArgumentException> { client.loginWithJwt("../sys", "telos-provisioner", tokenFile) }
        shouldThrow<IllegalArgumentException> { client.loginWithJwt("jwt-telos-mgmt-kr1", "a/b", tokenFile) }
        server.findAll(postRequestedFor(urlEqualTo("/v1/auth/jwt-telos-mgmt-kr1/login"))).size shouldBe 0
    }

    @Test
    fun `AppRole 은 다시 로그인하지 못해 최대 TTL 까지 갱신만 한다`() {
        server.stubFor(
            post("/v1/sys/wrapping/unwrap").willReturn(aResponse().withBody("""{"data":{"secret_id":"sid-1"}}""")),
        )
        server.stubFor(
            post("/v1/auth/approle/login")
                .willReturn(aResponse().withBody("""{"auth":{"client_token":"tok-a","lease_duration":3600,"renewable":true}}""")),
        )
        stubRenew("tok-a", 1800)
        client.loginWithWrappedSecretId("telos-provisioner", "wrap-1")
        clock.advance(Duration.ofSeconds(2401))
        read()
        kvReadsWith("tok-a") shouldBe 1
        server.findAll(postRequestedFor(urlEqualTo("/v1/auth/approle/login"))).size shouldBe 1
    }

    private class MutableClock(
        private var now: Instant,
    ) : Clock() {
        fun advance(d: Duration) {
            now = now.plus(d)
        }

        override fun instant(): Instant = now

        override fun getZone() = ZoneOffset.UTC

        override fun withZone(zone: java.time.ZoneId?): Clock = this
    }
}
