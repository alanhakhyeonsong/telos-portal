package io.telos.portal.common.openbao

import com.github.tomakehurst.wiremock.WireMockServer
import com.github.tomakehurst.wiremock.client.WireMock.aResponse
import com.github.tomakehurst.wiremock.client.WireMock.equalTo
import com.github.tomakehurst.wiremock.client.WireMock.equalToJson
import com.github.tomakehurst.wiremock.client.WireMock.get
import com.github.tomakehurst.wiremock.client.WireMock.post
import com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor
import com.github.tomakehurst.wiremock.client.WireMock.put
import com.github.tomakehurst.wiremock.client.WireMock.putRequestedFor
import com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo
import com.github.tomakehurst.wiremock.core.WireMockConfiguration.options
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import io.telos.portal.common.http.ToolApiException
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/** OpenBao 2.7 API 계약 (2026-11-23 실측 흐름: 래핑 해제 → AppRole 로그인 → KV v2) */
class OpenBaoClientTest {
    private val server = WireMockServer(options().dynamicPort())
    private lateinit var client: OpenBaoClient

    @BeforeEach
    fun start() {
        server.start()
        client = OpenBaoClient(server.baseUrl())
        server.stubFor(
            post("/v1/sys/wrapping/unwrap")
                .withHeader("X-Vault-Token", equalTo("wrap-1"))
                .willReturn(aResponse().withBody("""{"data":{"secret_id":"sid-1","secret_id_accessor":"a"}}""")),
        )
        server.stubFor(
            post("/v1/auth/approle/login")
                .withRequestBody(equalToJson("""{"role_id":"telos-provisioner","secret_id":"sid-1"}"""))
                .willReturn(aResponse().withBody("""{"auth":{"client_token":"tok-1","lease_duration":3600}}""")),
        )
    }

    @AfterEach
    fun stop() = server.stop()

    @Test
    fun `래핑을 풀어 로그인하고 토큰으로 KV 를 읽는다`() {
        server.stubFor(
            get("/v1/kv/data/tenants/team-a/container-registry/pull")
                .withHeader("X-Vault-Token", equalTo("tok-1"))
                .willReturn(aResponse().withBody("""{"data":{"data":{"username":"u","password":"p"},"metadata":{"version":2}}}""")),
        )
        client.loginWithWrappedSecretId("telos-provisioner", "wrap-1")
        client.loggedIn shouldBe true
        client.kvRead("tenants/team-a/container-registry/pull") shouldBe mapOf("username" to "u", "password" to "p")
    }

    @Test
    fun `없는 KV 경로는 null 이다`() {
        server.stubFor(get("/v1/kv/data/tenants/team-a/x").willReturn(aResponse().withStatus(404).withBody("""{"errors":[]}""")))
        client.loginWithWrappedSecretId("telos-provisioner", "wrap-1")
        client.kvRead("tenants/team-a/x") shouldBe null
    }

    @Test
    fun `KV 쓰기는 data 로 감싼다`() {
        server.stubFor(post("/v1/kv/data/tenants/team-a/y").willReturn(aResponse().withBody("""{"data":{"version":1}}""")))
        client.loginWithWrappedSecretId("telos-provisioner", "wrap-1")
        client.kvWrite("tenants/team-a/y", mapOf("k" to "v"))
        server.verify(
            postRequestedFor(urlEqualTo("/v1/kv/data/tenants/team-a/y"))
                .withHeader("X-Vault-Token", equalTo("tok-1"))
                .withRequestBody(equalToJson("""{"data":{"k":"v"}}""")),
        )
    }

    @Test
    fun `정책 거부(403)는 예외다`() {
        server.stubFor(get("/v1/kv/data/platform/ci-engine/break-glass").willReturn(aResponse().withStatus(403)))
        client.loginWithWrappedSecretId("telos-provisioner", "wrap-1")
        shouldThrow<ToolApiException> { client.kvRead("platform/ci-engine/break-glass") }.status shouldBe 403
    }

    @Test
    fun `이미 쓴 래핑 토큰은 로그인 실패다`() {
        server.stubFor(post("/v1/sys/wrapping/unwrap").withHeader("X-Vault-Token", equalTo("used")).willReturn(aResponse().withStatus(400)))
        shouldThrow<ToolApiException> { client.loginWithWrappedSecretId("telos-provisioner", "used") }
        client.loggedIn shouldBe false
    }

    @Test
    fun `토큰 폐기 뒤에는 로그아웃 상태다`() {
        server.stubFor(post("/v1/auth/token/revoke-self").willReturn(aResponse().withStatus(204)))
        client.loginWithWrappedSecretId("telos-provisioner", "wrap-1")
        client.revokeSelf()
        client.loggedIn shouldBe false
    }

    @Test
    fun `Transit 키 존재 확인과 생성 (내보내기 끔)`() {
        server.stubFor(get("/v1/transit/keys/cosign-a").willReturn(aResponse().withBody("""{"data":{"name":"cosign-a"}}""")))
        server.stubFor(get("/v1/transit/keys/cosign-b").willReturn(aResponse().withStatus(404)))
        server.stubFor(post("/v1/transit/keys/cosign-b").willReturn(aResponse().withStatus(204)))
        client.loginWithWrappedSecretId("telos-provisioner", "wrap-1")
        client.transitKeyExists("cosign-a") shouldBe true
        client.transitKeyExists("cosign-b") shouldBe false
        client.createTransitKey("cosign-b", "ecdsa-p256")
        server.verify(
            postRequestedFor(urlEqualTo("/v1/transit/keys/cosign-b"))
                .withRequestBody(equalToJson("""{"type":"ecdsa-p256","exportable":false,"allow_plaintext_backup":false}""")),
        )
    }

    @Test
    fun `Transit 최신 버전 공개키, 없으면 null`() {
        server.stubFor(
            get("/v1/transit/keys/cosign-a").willReturn(
                aResponse().withBody(
                    """{"data":{"latest_version":2,"keys":{"1":{"public_key":"OLD"},"2":{"public_key":"NEW"}}}}""",
                ),
            ),
        )
        server.stubFor(get("/v1/transit/keys/cosign-b").willReturn(aResponse().withStatus(404)))
        client.loginWithWrappedSecretId("telos-provisioner", "wrap-1")
        client.transitLatestPublicKey("cosign-a") shouldBe "NEW"
        client.transitLatestPublicKey("cosign-b") shouldBe null
    }

    @Test
    fun `정책 읽기·쓰기와 JWT 역할 읽기 (숫자·목록 값)`() {
        server.stubFor(
            get(
                "/v1/sys/policies/acl/eso-telos-alpha-a",
            ).willReturn(aResponse().withBody("""{"data":{"name":"x","policy":"path \"a\" {}\n"}}""")),
        )
        server.stubFor(get("/v1/sys/policies/acl/none").willReturn(aResponse().withStatus(404)))
        server.stubFor(put("/v1/sys/policies/acl/p").willReturn(aResponse().withStatus(204)))
        server.stubFor(
            get("/v1/auth/jwt-telos-alpha/role/eso-a")
                .willReturn(
                    aResponse().withBody("""{"data":{"bound_audiences":["openbao"],"token_ttl":600,"bound_subject":"s","x":null}}"""),
                ),
        )
        client.loginWithWrappedSecretId("telos-provisioner", "wrap-1")
        client.readPolicy("eso-telos-alpha-a") shouldBe "path \"a\" {}\n"
        client.readPolicy("none") shouldBe null
        client.writePolicy("p", "body")
        server.verify(putRequestedFor(urlEqualTo("/v1/sys/policies/acl/p")).withRequestBody(equalToJson("""{"policy":"body"}""")))
        client.readJwtRole("jwt-telos-alpha", "eso-a") shouldBe
            mapOf("bound_audiences" to listOf("openbao"), "token_ttl" to 600L, "bound_subject" to "s", "x" to null)
    }
}
