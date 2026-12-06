package io.telos.portal.web

import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import io.telos.portal.TestPostgres
import io.telos.portal.delivery.application.port.inbound.observe.ObserveDeliveryCommand
import io.telos.portal.delivery.application.port.inbound.observe.ObserveDeliveryInPort
import io.telos.portal.delivery.application.port.inbound.observe.ObserveOutcome
import io.telos.portal.delivery.application.port.outbound.record.DeliveryRecordOutPort
import io.telos.portal.delivery.domain.model.AppName
import io.telos.portal.delivery.domain.model.BuildFinished
import io.telos.portal.delivery.domain.model.BuildResult
import io.telos.portal.delivery.domain.model.BuildStarted
import io.telos.portal.delivery.domain.model.CommitSha
import io.telos.portal.delivery.domain.model.DeliveryKey
import io.telos.portal.delivery.domain.model.DeliveryRecord
import io.telos.portal.delivery.domain.model.DeliveryScope
import io.telos.portal.delivery.domain.model.EnvironmentId
import io.telos.portal.delivery.domain.model.GitOpsApplied
import io.telos.portal.delivery.domain.model.HealthStatus
import io.telos.portal.delivery.domain.model.ImageDigest
import io.telos.portal.delivery.domain.model.ImageInfo
import io.telos.portal.delivery.domain.model.SyncObserved
import io.telos.portal.delivery.domain.model.SyncStatus
import io.telos.portal.delivery.domain.model.TenantId
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Import
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.oidcLogin
import org.springframework.test.context.ActiveProfiles
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.get
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper
import java.time.Instant
import java.util.UUID

/** 배포 기록 저장(PostgreSQL)과 조회 API (design.md §3.11.3·§3.13.5, 5-5 P4). 시험마다 앱 이름을 따로 써 기록이 섞이지 않게 한다 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestPostgres::class)
class DeliveryApiTest {
    @Autowired
    lateinit var mvc: MockMvc

    @Autowired
    lateinit var observe: ObserveDeliveryInPort

    @Autowired
    lateinit var records: DeliveryRecordOutPort

    private val json = JsonMapper()

    private val viewer =
        oidcLogin().idToken { it.subject("sub-viewer").claim("preferred_username", "viewer").claim("groups", listOf("tenant-team-a")) }

    private val t0 = Instant.parse("2026-11-24T01:00:00Z")
    private val gitops = CommitSha("b".repeat(40))
    private val digest = ImageDigest("sha256:" + "d".repeat(64))

    private fun scope(app: String) = DeliveryScope(TenantId("team-a"), AppName(app), EnvironmentId("alpha"))

    private fun sha(i: Int) = CommitSha(i.toString(16).padStart(40, '0'))

    private fun path(app: String) = "/api/teams/team-a/apps/$app/environments/alpha/deliveries"

    private fun read(
        url: String,
        vararg params: Pair<String, String>,
    ): JsonNode {
        val res =
            mvc
                .get(url) {
                    with(viewer)
                    params.forEach { (k, v) -> param(k, v) }
                }.andExpect { status { isOk() } }
                .andReturn()
                .response
        return json.readTree(res.contentAsString)
    }

    @Test
    fun `커밋 하나가 DEPLOYED 까지 기록되고 상세 API 로 읽힌다`() {
        val key = DeliveryKey(scope("flow"), sha(1), 7)
        observe.observe(ObserveDeliveryCommand(key, BuildStarted(7, t0))) shouldBe ObserveOutcome.CREATED
        observe.observe(
            ObserveDeliveryCommand(key, BuildFinished(7, BuildResult.SUCCESS, ImageInfo(digest, true), t0.plusSeconds(60))),
        ) shouldBe
            ObserveOutcome.ADVANCED
        observe.observe(ObserveDeliveryCommand(key, GitOpsApplied(gitops, t0.plusSeconds(70)))) shouldBe ObserveOutcome.ADVANCED
        observe.observe(
            ObserveDeliveryCommand(key, SyncObserved(gitops, SyncStatus.SYNCED, HealthStatus.HEALTHY, false, t0.plusSeconds(90))),
        ) shouldBe ObserveOutcome.ADVANCED
        // 다른 빌드의 관찰은 이 기록을 바꾸지 않는다
        observe.observe(ObserveDeliveryCommand(key, BuildStarted(8, t0.plusSeconds(100)))) shouldBe ObserveOutcome.IGNORED

        val body = read("${path("flow")}/${sha(1)}")
        body.get("status").asString() shouldBe "DEPLOYED"
        body.get("commitSha").asString() shouldBe sha(1).value
        body.get("build").get("number").asLong() shouldBe 7
        body.get("build").get("result").asString() shouldBe "SUCCESS"
        body.get("build").get("startedAt").asString() shouldBe "2026-11-24T01:00:00Z"
        body.get("image").get("digest").asString() shouldBe digest.value
        body.get("image").get("signed").asBoolean() shouldBe true
        body.get("gitops").get("revision").asString() shouldBe gitops.value
        body.get("sync").get("healthStatus").asString() shouldBe "HEALTHY"
        // 배포 시각은 DEPLOYED 가 된 동기화 관찰 시각이고 DB 를 거쳐 그대로 읽힌다 (Flyway V4)
        body.get("deployedAt").asString() shouldBe "2026-11-24T01:01:30Z"
        records.find(key)!!.deployedAt shouldBe t0.plusSeconds(90)
        records.find(key)!!.version shouldBe 3
    }

    @Test
    fun `목록은 최근 것부터 커서로 끝까지 겹치지 않게 이어진다`() {
        val s = scope("paging")
        (1..5).forEach { observe.observe(ObserveDeliveryCommand(DeliveryKey(s, sha(it)), BuildStarted(it.toLong(), t0))) }

        val seen = mutableListOf<String>()
        var cursor: String? = null
        var pages = 0
        do {
            val body = read(path("paging"), "limit" to "2", *listOfNotNull(cursor?.let { "cursor" to it }).toTypedArray())
            val items = body.get("items")
            (0 until items.size()).forEach { seen += items.get(it).get("commitSha").asString() }
            cursor = body.get("nextCursor").takeUnless { it.isNull }?.asString()
            pages++
        } while (cursor != null)

        pages shouldBe 3
        seen shouldContainExactly (5 downTo 1).map { sha(it).value }
    }

    @Test
    fun `기록이 없으면 빈 배열과 null 커서, 없는 커밋은 404 DELIVERY_NOT_FOUND`() {
        val body = read(path("empty"))
        body.get("items").size() shouldBe 0
        body.get("nextCursor").isNull shouldBe true
        mvc
            .get("${path("empty")}/${sha(9)}") { with(viewer) }
            .andExpect {
                status { isNotFound() }
                jsonPath("$.code") { value("DELIVERY_NOT_FOUND") }
            }
    }

    @Test
    fun `저장소는 같은 키를 두 번 열지 않고, 옛 version 으로는 고치지 않는다`() {
        val key = DeliveryKey(scope("store"), sha(2), 1)
        observe.observe(ObserveDeliveryCommand(key, BuildStarted(1, t0)))
        val current = records.find(key)!!
        val duplicate = DeliveryRecord.open(UUID.randomUUID(), key, BuildStarted(1, t0), t0)!!
        records.insert(duplicate) shouldBe false

        val next = current.apply(GitOpsApplied(gitops, t0), t0)!!
        records.update(next, current.version) shouldBe true
        records.update(next, current.version) shouldBe false
        records.find(key)!!.version shouldBe current.version + 1
    }

    @Test
    fun `보관 정리는 기간이 지난 기록을 지우되 범위마다 최근 DEPLOYED 는 남긴다 (PostgreSQL)`() {
        val s = scope("purge")
        val old = Instant.parse("2024-01-01T00:00:00Z")

        fun deployed(
            i: Int,
            at: Instant,
        ): DeliveryRecord =
            DeliveryRecord
                .open(UUID.randomUUID(), DeliveryKey(s, sha(i)), GitOpsApplied(gitops, at), at)!!
                .apply(SyncObserved(gitops, SyncStatus.SYNCED, HealthStatus.HEALTHY, false, at), at)!!
        records.insert(deployed(1, old)) shouldBe true
        records.insert(deployed(2, old.plusSeconds(60))) shouldBe true
        records.insert(DeliveryRecord.open(UUID.randomUUID(), DeliveryKey(s, sha(3)), BuildStarted(1, old), old)!!) shouldBe true
        records.insert(DeliveryRecord.open(UUID.randomUUID(), DeliveryKey(s, sha(4)), BuildStarted(1, t0), Instant.now())!!) shouldBe true

        records.purge(Instant.parse("2025-01-01T00:00:00Z"), 1) shouldBe 2
        records.find(DeliveryKey(s, sha(1))) shouldBe null
        records.find(DeliveryKey(s, sha(2)))!!.status.name shouldBe "DEPLOYED"
        records.find(DeliveryKey(s, sha(3))) shouldBe null
        records.find(DeliveryKey(s, sha(4), 1))!!.status.name shouldBe "BUILDING"
    }

    @Test
    fun `같은 커밋의 재빌드는 따로 기록되고 상세는 build 로 고른다, 없으면 가장 새 빌드다 (V6, FX-D1)`() {
        val s = scope("rebuild")
        observe.observe(ObserveDeliveryCommand(DeliveryKey(s, sha(5), 16), BuildStarted(16, t0))) shouldBe ObserveOutcome.CREATED
        observe.observe(ObserveDeliveryCommand(DeliveryKey(s, sha(5), 17), BuildStarted(17, t0.plusSeconds(60)))) shouldBe
            ObserveOutcome.CREATED
        // 빌드 번호 없이 와도 관찰의 번호로 그 빌드 기록을 찾는다
        observe.observe(
            ObserveDeliveryCommand(
                DeliveryKey(s, sha(5)),
                BuildFinished(16, BuildResult.SUCCESS, ImageInfo(digest, true), t0.plusSeconds(90)),
            ),
        ) shouldBe ObserveOutcome.ADVANCED

        records.latest(s, sha(5))!!.key.buildNumber shouldBe 17
        read("${path("rebuild")}/${sha(5)}").get("build").get("number").asLong() shouldBe 17
        read("${path("rebuild")}/${sha(5)}", "build" to "16").get("status").asString() shouldBe "CI_SUCCEEDED"
        mvc
            .get("${path("rebuild")}/${sha(5)}?build=99") { with(viewer) }
            .andExpect {
                status { isNotFound() }
                jsonPath("$.code") { value("DELIVERY_NOT_FOUND") }
            }
        read(path("rebuild")).get("items").size() shouldBe 2
    }

    @Test
    fun `빌드 번호 없는 기록은 커밋마다 하나다 (NULLS NOT DISTINCT)`() {
        val s = scope("nobuild")
        val first = DeliveryRecord.open(UUID.randomUUID(), DeliveryKey(s, sha(6)), GitOpsApplied(gitops, t0), t0)!!
        val second = DeliveryRecord.open(UUID.randomUUID(), DeliveryKey(s, sha(6)), GitOpsApplied(gitops, t0), t0)!!
        records.insert(first) shouldBe true
        records.insert(second) shouldBe false
        records.find(DeliveryKey(s, sha(6)))!!.id shouldBe first.id
    }
}
