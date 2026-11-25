package io.telos.portal.common.harbor

import com.github.tomakehurst.wiremock.WireMockServer
import com.github.tomakehurst.wiremock.client.WireMock.aResponse
import com.github.tomakehurst.wiremock.client.WireMock.delete
import com.github.tomakehurst.wiremock.client.WireMock.deleteRequestedFor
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
import io.kotest.matchers.string.shouldNotContain
import io.telos.portal.common.http.ToolApiException
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/** Harbor v2.16.0 API 계약 (2026-11-23 실측) */
class HarborClientTest {
    private val server = WireMockServer(options().dynamicPort())
    private lateinit var client: HarborClient

    @BeforeEach
    fun start() {
        server.start()
        client = HarborClient(server.baseUrl(), "robot\$telos-provisioner", "s3cret")
    }

    @AfterEach
    fun stop() = server.stop()

    @Test
    fun `프로젝트는 목록 검색 뒤 정확히 같은 이름을 고르고 없으면 null`() {
        server.stubFor(
            get("/api/v2.0/projects?name=team-a&page_size=100&with_detail=false")
                .withHeader("Authorization", equalTo("Basic cm9ib3QkdGVsb3MtcHJvdmlzaW9uZXI6czNjcmV0"))
                .willReturn(
                    aResponse().withBody(
                        """[{"project_id":8,"name":"team-a-cache","metadata":{"public":"false"}},
                           {"project_id":9,"name":"team-a","metadata":{"public":"false"}}]""",
                    ),
                ),
        )
        server.stubFor(get("/api/v2.0/projects?name=none&page_size=100&with_detail=false").willReturn(aResponse().withBody("[]")))
        client.findProject("team-a") shouldBe HarborProject(9, "team-a", false)
        client.findProject("none") shouldBe null
    }

    @Test
    fun `프로젝트 생성은 private 에 push 때 취약점 스캔을 켜고 만든 뒤 조회한다`() {
        server.stubFor(
            post("/api/v2.0/projects")
                .withRequestBody(equalToJson("""{"project_name":"team-a","metadata":{"public":"false","auto_scan":"true"}}"""))
                .willReturn(aResponse().withStatus(201)),
        )
        server.stubFor(
            get("/api/v2.0/projects?name=team-a&page_size=100&with_detail=false")
                .willReturn(aResponse().withBody("""[{"project_id":10,"name":"team-a","metadata":{"public":"false"}}]""")),
        )
        client.createProject("team-a").id shouldBe 10L
    }

    @Test
    fun `프로젝트 robot 은 q 필터로 조회하고 권한 동작을 모은다`() {
        server.stubFor(
            get("/api/v2.0/robots?page_size=100&q=Level%3Dproject%2CProjectID%3D10")
                .willReturn(
                    aResponse().withBody(
                        """[{"id":5,"name":"robot${'$'}team-a+ci-push","description":"d","expires_at":1800000000,
                           "permissions":[{"kind":"project","namespace":"team-a","access":[{"resource":"repository","action":"push"},
                           {"resource":"repository","action":"pull"}]}]}]""",
                    ),
                ),
        )
        client.listProjectRobots(10) shouldBe listOf(HarborRobot(5, "robot\$team-a+ci-push", setOf("push", "pull"), 1800000000, "d"))
    }

    @Test
    fun `robot 생성 응답의 비밀값은 toString 에 나오지 않는다`() {
        server.stubFor(
            post("/api/v2.0/robots")
                .withRequestBody(
                    equalToJson(
                        """{"name":"pull","description":"telos-managed tenant=team-a","duration":90,"level":"project","disable":false,
                           "permissions":[{"kind":"project","namespace":"team-a","access":[{"resource":"repository","action":"pull"}]}]}""",
                    ),
                ).willReturn(
                    aResponse()
                        .withStatus(
                            201,
                        ).withBody("""{"id":6,"name":"robot${'$'}team-a+pull","secret":"rs3cret","expires_at":1800000000}"""),
                ),
        )
        val created = client.createProjectRobot("team-a", "pull", setOf("pull"), 90, "telos-managed tenant=team-a")
        created.secret shouldBe "rs3cret"
        created.toString() shouldNotContain "rs3cret"
    }

    @Test
    fun `생성자 권한 밖 robot 생성은 403 예외다`() {
        server.stubFor(
            post(
                "/api/v2.0/robots",
            ).willReturn(aResponse().withStatus(403).withBody("""{"errors":[{"message":"permission scope is invalid"}]}""")),
        )
        shouldThrow<ToolApiException> { client.createProjectRobot("team-a", "ci-push", setOf("push", "pull"), 90, "d") }.status shouldBe 403
    }

    @Test
    fun `메타데이터가 없는 키는 POST 로 만든다 (없는 키 PUT 은 200 이지만 바뀌지 않는다, 2026-11-25 실측)`() {
        server.stubFor(
            get("/api/v2.0/projects/team-a/metadatas/")
                .withHeader("X-Is-Resource-Name", equalTo("true"))
                .willReturn(aResponse().withBody("""{"public":"false"}""")),
        )
        server.stubFor(post("/api/v2.0/projects/team-a/metadatas/").willReturn(aResponse()))
        client.projectMetadata("team-a") shouldBe mapOf("public" to "false")
        client.setProjectMetadata("team-a", HarborMetadata.AUTO_SCAN, "true")
        server.verify(
            postRequestedFor(urlEqualTo("/api/v2.0/projects/team-a/metadatas/")).withRequestBody(equalToJson("""{"auto_scan":"true"}""")),
        )
        server.verify(0, putRequestedFor(urlEqualTo("/api/v2.0/projects/team-a/metadatas/auto_scan")))
    }

    @Test
    fun `메타데이터가 있는 키는 PUT 으로 바꾼다 (있는 키 POST 는 409)`() {
        server.stubFor(
            get("/api/v2.0/projects/team-a/metadatas/").willReturn(aResponse().withBody("""{"public":"false","auto_scan":"false"}""")),
        )
        server.stubFor(put("/api/v2.0/projects/team-a/metadatas/auto_scan").willReturn(aResponse()))
        client.setProjectMetadata("team-a", HarborMetadata.AUTO_SCAN, "true")
        server.verify(
            putRequestedFor(
                urlEqualTo("/api/v2.0/projects/team-a/metadatas/auto_scan"),
            ).withRequestBody(equalToJson("""{"auto_scan":"true"}""")),
        )
        server.verify(0, postRequestedFor(urlEqualTo("/api/v2.0/projects/team-a/metadatas/")))
    }

    @Test
    fun `불변 규칙 패턴 조회와 추가`() {
        server.stubFor(
            get("/api/v2.0/projects/team-a/immutabletagrules")
                .willReturn(
                    aResponse().withBody("""[{"id":1,"tag_selectors":[{"kind":"doublestar","decoration":"matches","pattern":"**"}]}]"""),
                ),
        )
        server.stubFor(post("/api/v2.0/projects/team-a/immutabletagrules").willReturn(aResponse().withStatus(201)))
        client.immutableTagPatterns("team-a") shouldBe listOf("**")
        client.addImmutableTagRule("team-a", "*-*-*")
        server.verify(
            postRequestedFor(urlEqualTo("/api/v2.0/projects/team-a/immutabletagrules"))
                .withRequestBody(equalToJson("""{"action":"immutable","tag_selectors":[{"pattern":"*-*-*"}]}""", true, true)),
        )
    }

    @Test
    fun `그룹 멤버는 OIDC 그룹(type 3)으로 추가하고 사용자 멤버는 목록에서 뺀다`() {
        server.stubFor(
            get("/api/v2.0/projects/team-a/members?page_size=100")
                .willReturn(
                    aResponse().withBody(
                        """[{"id":1,"entity_name":"admin","entity_type":"u","role_id":1},
                           {"id":2,"entity_name":"telos-viewers","entity_type":"g","role_id":5}]""",
                    ),
                ),
        )
        server.stubFor(
            post("/api/v2.0/projects/team-a/members")
                .withRequestBody(equalToJson("""{"role_id":3,"member_group":{"group_name":"telos-operators","group_type":3}}"""))
                .willReturn(aResponse().withStatus(201)),
        )
        server.stubFor(put("/api/v2.0/projects/team-a/members/2").withRequestBody(equalToJson("""{"role_id":3}""")).willReturn(aResponse()))
        client.listGroupMembers("team-a") shouldBe listOf(HarborMember(2, "telos-viewers", 5))
        client.addGroupMember("team-a", "telos-operators", 3)
        client.updateMemberRole("team-a", 2, 3)
    }

    @Test
    fun `robot 삭제`() {
        server.stubFor(delete("/api/v2.0/robots/6").willReturn(aResponse()))
        client.deleteRobot(6)
        server.verify(deleteRequestedFor(urlEqualTo("/api/v2.0/robots/6")))
    }
}
