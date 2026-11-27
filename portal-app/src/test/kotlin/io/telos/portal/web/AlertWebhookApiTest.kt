package io.telos.portal.web

import io.kotest.matchers.shouldBe
import io.telos.portal.TestPostgres
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Import
import org.springframework.http.MediaType
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.test.context.ActiveProfiles
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.post
import tools.jackson.databind.json.JsonMapper

/**
 * Alertmanager 알림 수신 (계획 portal-observe-mgmt-delivery B3): 출처 토큰(alerting)과 경로, 멱등 upsert, 해소 통지,
 * 허용 목록, 형식이 틀린 알림만 건너뛰기, 본문 크기 상한. 저장은 실제 PostgreSQL(Flyway V5)이다
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestPostgres::class)
class AlertWebhookApiTest {
    @Autowired
    lateinit var mvc: MockMvc

    @Autowired
    lateinit var jdbc: JdbcClient

    private val json = JsonMapper()

    @BeforeEach
    fun clear() {
        jdbc.sql("delete from observe_alert").update()
    }

    private fun post(
        body: String,
        token: String? = TOKEN,
        path: String = PATH,
    ) = mvc
        .post(path) {
            contentType = MediaType.APPLICATION_JSON
            content = body
            token?.let { header("Authorization", "Bearer $it") }
        }.andReturn()
        .response

    private fun alert(
        fingerprint: String = FP,
        status: String = "firing",
        endsAt: String = "0001-01-01T00:00:00Z",
        extraLabels: Map<String, String> = emptyMap(),
    ): Map<String, Any> =
        mapOf(
            "status" to status,
            "labels" to
                mapOf(
                    "alertname" to "KubePodCrashLooping",
                    "severity" to "warning",
                    "cluster" to "alpha-kr1",
                    "namespace" to "app-team-sample-sample-app",
                    "pod" to "sample-app-1",
                ) + extraLabels,
            "annotations" to mapOf("summary" to "Pod 재시작 반복", "description" to "길게 쓴 설명"),
            "startsAt" to START,
            "endsAt" to endsAt,
            "fingerprint" to fingerprint,
        )

    private fun webhook(vararg alerts: Map<String, Any>): String =
        json.writeValueAsString(mapOf("version" to "4", "status" to "firing", "receiver" to "telos-portal", "alerts" to alerts.toList()))

    private fun rows() =
        jdbc
            .sql("select fingerprint, status, ends_at, alertname, namespace, summary from observe_alert order by fingerprint")
            .query { rs, _ ->
                mapOf(
                    "fingerprint" to rs.getString(1),
                    "status" to rs.getString(2),
                    "endsAt" to rs.getString(3),
                    "alertname" to rs.getString(4),
                    "namespace" to rs.getString(5),
                    "summary" to rs.getString(6),
                )
            }.list()

    @Test
    fun `받은 알림을 저장하고 같은 알림 재전송은 한 행으로 덮어쓴다`() {
        post(webhook(alert())).status shouldBe 204
        post(webhook(alert())).status shouldBe 204
        val stored = rows()
        stored.size shouldBe 1
        stored.single()["status"] shouldBe "FIRING"
        stored.single()["endsAt"] shouldBe null
        stored.single()["namespace"] shouldBe "app-team-sample-sample-app"
        stored.single()["summary"] shouldBe "Pod 재시작 반복"
    }

    @Test
    fun `해소 통지는 같은 행을 RESOLVED 와 endsAt 으로 바꾼다`() {
        post(webhook(alert())).status shouldBe 204
        post(webhook(alert(status = "resolved", endsAt = "2026-11-27T01:10:00Z"))).status shouldBe 204
        val stored = rows().single()
        stored["status"] shouldBe "RESOLVED"
        (stored["endsAt"] != null) shouldBe true
    }

    @Test
    fun `형식이 틀린 알림만 건너뛰고 나머지는 저장한다`() {
        post(webhook(alert(fingerprint = "not-a-fingerprint"), alert(fingerprint = "fedcba9876543210"))).status shouldBe 204
        rows().map { it["fingerprint"] } shouldBe listOf("fedcba9876543210")
    }

    @Test
    fun `토큰이 없으면 401, 다른 출처 토큰이면 403, 다른 출처 경로는 403`() {
        post(webhook(alert()), token = null).status shouldBe 401
        post(webhook(alert()), token = "test-ci-engine-token").status shouldBe 403
        post("""{"application":"x"}""", token = TOKEN, path = "/hooks/delivery/gitops-cd").status shouldBe 403
        rows().size shouldBe 0
    }

    @Test
    fun `JSON 이 아니거나 alerts 가 없으면 400 INVALID_ALERT_PAYLOAD`() {
        for (body in listOf("not json", "{}", """{"alerts": "x"}""")) {
            val res = post(body)
            res.status shouldBe 400
            res.contentType shouldBe "application/problem+json"
            json.readTree(res.contentAsString).get("code").asString() shouldBe "INVALID_ALERT_PAYLOAD"
        }
    }

    @Test
    fun `본문이 256 KiB 를 넘으면 413 PAYLOAD_TOO_LARGE`() {
        val big = webhook(alert(extraLabels = mapOf("padding" to "x".repeat(LIMIT))))
        val res = post(big)
        res.status shouldBe 413
        json.readTree(res.contentAsString).get("code").asString() shouldBe "PAYLOAD_TOO_LARGE"
        rows().size shouldBe 0
    }

    private companion object {
        const val PATH = "/hooks/observe/alertmanager"
        const val TOKEN = "test-alerting-token"
        const val FP = "0123456789abcdef"
        const val START = "2026-11-27T01:00:00Z"
        const val LIMIT = 256 * 1024
    }
}
