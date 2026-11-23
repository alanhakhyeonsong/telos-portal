package io.telos.portal.web

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldContainAll
import io.kotest.matchers.shouldBe
import io.telos.portal.TestPostgres
import io.telos.portal.authz.application.port.inbound.authorize.AuthorizationRequest
import io.telos.portal.authz.application.port.inbound.authorize.AuthorizeInPort
import io.telos.portal.authz.application.port.outbound.audit.AuditOutPort
import io.telos.portal.authz.domain.exception.InvalidResourceException
import io.telos.portal.authz.domain.model.DecisionReason
import io.telos.portal.authz.domain.model.Principal
import io.telos.portal.authz.domain.model.TenantId
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.context.annotation.Import
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.context.ActiveProfiles
import java.time.Instant
import java.time.YearMonth
import java.time.ZoneOffset
import java.util.UUID

/** 판정은 모두 감사 기록에 남고(design.md §3.13.9), 월 파티션이 만들어진다 (5-5 P3) */
@SpringBootTest
@ActiveProfiles("test")
@Import(TestPostgres::class)
class AuditRecordTest {
    @Autowired
    lateinit var authorize: AuthorizeInPort

    @Autowired
    lateinit var audit: AuditOutPort

    @Autowired
    lateinit var jdbc: JdbcTemplate

    private val dev = Principal("sub-dev", "dev", listOf(TenantId("team-a")), emptySet(), setOf("tenant-team-a"))

    private fun row(requestId: String) =
        jdbc.queryForMap(
            "select decision, username, action, resource, matched, policy_revision from audit_event where request_id = ?",
            requestId,
        )

    @Test
    fun `허용, 다른 팀, 형식 오류 모두 기록한다`() {
        val ok = UUID.randomUUID().toString()
        authorize.authorize(AuthorizationRequest(dev, "deploy:Rollback", "trn:telos:alpha:team-a:app/web", ok)).reason shouldBe
            DecisionReason.ALLOW
        row(ok)["decision"] shouldBe "ALLOW"
        row(ok)["matched"] shouldBe "role:developer"
        (row(ok)["policy_revision"] as String).length shouldBe 12

        val other = UUID.randomUUID().toString()
        authorize.authorize(AuthorizationRequest(dev, "deploy:Read", "trn:telos:alpha:team-b:app/web", other)).reason shouldBe
            DecisionReason.OTHER_TEAM
        row(other)["decision"] shouldBe "OTHER_TEAM"

        val bad = UUID.randomUUID().toString()
        shouldThrow<InvalidResourceException> {
            authorize.authorize(
                AuthorizationRequest(dev, "deploy", "trn:telos:alpha:team-a:app/web", bad),
            )
        }
        row(bad)["decision"] shouldBe "INVALID"
    }

    @Test
    fun `이번 달과 다음 달 파티션을 만들고 기록은 월 파티션에 들어간다`() {
        val now = Instant.now()
        audit.maintain(now, 12)
        val m = YearMonth.from(now.atZone(ZoneOffset.UTC))
        val names = listOf(m, m.plusMonths(1)).map { "audit_event_y%04dm%02d".format(it.year, it.monthValue) }
        jdbc.queryForList("select tablename from pg_tables where tablename like 'audit_event_y%'", String::class.java) shouldContainAll
            names
        val id = UUID.randomUUID().toString()
        authorize.authorize(AuthorizationRequest(dev, "deploy:Read", "trn:telos:alpha:team-a:app/web", id))
        jdbc.queryForObject("select tableoid::regclass::text from audit_event where request_id = ?", String::class.java, id) shouldBe
            names[0]
    }
}
