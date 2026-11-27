package io.telos.portal.common.kubernetes

import io.fabric8.kubernetes.client.server.mock.KubernetesMockServer
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

/** TokenReview 요청 계약 (authentication.k8s.io/v1): audience 를 요청에 싣고, 인증됐고 그 audience 가 돌아올 때만 사용자 이름을 준다 */
class TokenReviewerTest {
    private val server = KubernetesMockServer(false)
    private lateinit var reviewer: TokenReviewer
    private val path = "/apis/authentication.k8s.io/v1/tokenreviews"

    @BeforeEach
    fun start() {
        server.init()
        reviewer = TokenReviewer(server.createClient())
    }

    @AfterEach
    fun stop() {
        reviewer.close()
        server.destroy()
    }

    private fun respond(status: String) =
        server
            .expect()
            .post()
            .withPath(path)
            .andReturn(201, """{"apiVersion":"authentication.k8s.io/v1","kind":"TokenReview","status":$status}""")
            .once()

    @Test
    fun `인증되고 audience 가 맞으면 사용자 이름`() {
        respond(
            """{"authenticated":true,"audiences":["telos-provisioner"],
               "user":{"username":"system:serviceaccount:app-platform-portal-api:portal-api"}}""",
        )
        reviewer.authenticatedUser("tok", "telos-provisioner") shouldBe "system:serviceaccount:app-platform-portal-api:portal-api"
        val body = server.takeRequest(1, TimeUnit.SECONDS)!!.body.readUtf8()
        body shouldContain "\"audiences\":[\"telos-provisioner\"]"
        body shouldContain "\"token\":\"tok\""
    }

    @Test
    fun `인증되지 않았거나 audience 가 다르면 null`() {
        respond("""{"authenticated":false,"error":"invalid"}""")
        reviewer.authenticatedUser("tok", "telos-provisioner") shouldBe null
        respond("""{"authenticated":true,"audiences":["openbao"],"user":{"username":"system:serviceaccount:x:y"}}""")
        reviewer.authenticatedUser("tok", "telos-provisioner") shouldBe null
    }
}
