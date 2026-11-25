package io.telos.portal.common.keycloak

import com.github.tomakehurst.wiremock.WireMockServer
import com.github.tomakehurst.wiremock.client.WireMock.aResponse
import com.github.tomakehurst.wiremock.client.WireMock.containing
import com.github.tomakehurst.wiremock.client.WireMock.equalTo
import com.github.tomakehurst.wiremock.client.WireMock.equalToJson
import com.github.tomakehurst.wiremock.client.WireMock.get
import com.github.tomakehurst.wiremock.client.WireMock.post
import com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor
import com.github.tomakehurst.wiremock.client.WireMock.put
import com.github.tomakehurst.wiremock.client.WireMock.putRequestedFor
import com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo
import com.github.tomakehurst.wiremock.core.WireMockConfiguration.options
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldNotContain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/** Keycloak 26.8.2 관리 API 계약 (2026-11-23 실측) */
class KeycloakAdminClientTest {
    private val server = WireMockServer(options().dynamicPort())
    private lateinit var client: KeycloakAdminClient

    @BeforeEach
    fun start() {
        server.start()
        client = KeycloakAdminClient(server.baseUrl(), "telos", "telos-provisioner", "cs")
        server.stubFor(
            post("/realms/telos/protocol/openid-connect/token")
                .withRequestBody(containing("grant_type=client_credentials"))
                .withRequestBody(containing("client_secret=cs"))
                .willReturn(aResponse().withBody("""{"access_token":"at","expires_in":600}""")),
        )
    }

    @AfterEach
    fun stop() = server.stop()

    @Test
    fun `최상위 그룹을 정확한 이름으로 찾고 하위 그룹은 고르지 않는다`() {
        server.stubFor(
            get("/admin/realms/telos/groups?search=tenant-a&exact=true&briefRepresentation=false")
                .withHeader("Authorization", equalTo("Bearer at"))
                .willReturn(
                    aResponse().withBody(
                        """[{"id":"sub","name":"tenant-a","path":"/x/tenant-a"},
                           {"id":"g1","name":"tenant-a","path":"/tenant-a","description":"telos-managed tenant=a"}]""",
                    ),
                ),
        )
        server.stubFor(
            get("/admin/realms/telos/groups?search=none&exact=true&briefRepresentation=false").willReturn(aResponse().withBody("[]")),
        )
        client.findTopLevelGroup("tenant-a") shouldBe KeycloakGroup("g1", "tenant-a", "telos-managed tenant=a")
        client.findTopLevelGroup("none") shouldBe null
    }

    @Test
    fun `사용자 그룹 소속 추가는 본문 없는 PUT 이고 204 다 (이미 소속이어도 같다)`() {
        server.stubFor(
            put("/admin/realms/telos/users/u1/groups/g1")
                .withHeader("Authorization", equalTo("Bearer at"))
                .willReturn(aResponse().withStatus(204)),
        )
        client.addUserToGroup("u1", "g1")
        server.verify(putRequestedFor(urlEqualTo("/admin/realms/telos/users/u1/groups/g1")))
    }

    @Test
    fun `그룹 생성은 Location 에서 ID 를 읽고 토큰은 재사용한다`() {
        server.stubFor(
            post("/admin/realms/telos/groups")
                .withRequestBody(equalToJson("""{"name":"tenant-b","description":"d"}"""))
                .willReturn(aResponse().withStatus(201).withHeader("Location", "http://x/admin/realms/telos/groups/g2")),
        )
        server.stubFor(
            put(
                "/admin/realms/telos/groups/g2",
            ).withRequestBody(equalToJson("""{"name":"tenant-b","description":"d2"}""")).willReturn(aResponse().withStatus(204)),
        )
        val g = client.createTopLevelGroup("tenant-b", "d")
        g shouldBe KeycloakGroup("g2", "tenant-b", "d")
        client.updateGroupDescription(g, "d2")
        server.verify(1, postRequestedFor(urlEqualTo("/realms/telos/protocol/openid-connect/token")))
    }

    @Test
    fun `toString 에 비밀값이 없다`() {
        client.toString() shouldNotContain "cs)"
    }
}
