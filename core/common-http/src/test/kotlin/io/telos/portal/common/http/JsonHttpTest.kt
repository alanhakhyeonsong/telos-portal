package io.telos.portal.common.http

import com.github.tomakehurst.wiremock.WireMockServer
import com.github.tomakehurst.wiremock.client.WireMock.aResponse
import com.github.tomakehurst.wiremock.client.WireMock.equalTo
import com.github.tomakehurst.wiremock.client.WireMock.get
import com.github.tomakehurst.wiremock.client.WireMock.post
import com.github.tomakehurst.wiremock.core.WireMockConfiguration.options
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldNotContain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

class JsonHttpTest {
    private val server = WireMockServer(options().dynamicPort())
    private lateinit var http: JsonHttp

    @BeforeEach
    fun start() {
        server.start()
        http = JsonHttp(server.baseUrl(), { mapOf("Authorization" to "Bearer t") })
    }

    @AfterEach
    fun stop() = server.stop()

    @Test
    fun `헤더를 붙여 보내고 JSON 을 읽는다`() {
        server.stubFor(
            get("/a").withHeader("Authorization", equalTo("Bearer t")).willReturn(aResponse().withStatus(200).withBody("""{"x":1}""")),
        )
        http.send("GET", "/a").json()["x"].asInt() shouldBe 1
    }

    @Test
    fun `실패 상태는 예외이고 메시지에 본문을 넣지 않는다`() {
        server.stubFor(post("/s?q=1").willReturn(aResponse().withStatus(403).withBody("""{"secret":"leak"}""")))
        val e = shouldThrow<ToolApiException> { http.send("POST", "/s?q=1", mapOf("a" to "b")) }
        e.status shouldBe 403
        e.message shouldBe "POST /s → HTTP 403"
        e.message!! shouldNotContain "leak"
    }

    @Test
    fun `허용한 상태는 예외가 아니다`() {
        server.stubFor(get("/missing").willReturn(aResponse().withStatus(404)))
        http.send("GET", "/missing", accept = setOf(404)).status shouldBe 404
    }

    @Test
    fun `폼 인코딩과 경로 인코딩`() {
        JsonHttp.form(mapOf("a" to "x y", "b" to "&=")) shouldBe "a=x+y&b=%26%3D"
        JsonHttp.encode("robot\$a b") shouldBe "robot%24a%20b"
    }
}
