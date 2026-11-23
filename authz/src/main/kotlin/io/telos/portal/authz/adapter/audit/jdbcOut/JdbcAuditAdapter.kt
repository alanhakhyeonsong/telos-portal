package io.telos.portal.authz.adapter.audit.jdbcOut

import io.telos.portal.authz.AuthzPolicyEnabled
import io.telos.portal.authz.application.port.outbound.audit.AuditEntry
import io.telos.portal.authz.application.port.outbound.audit.AuditOutPort
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Component
import java.sql.Timestamp
import java.time.Instant
import java.time.YearMonth
import java.time.ZoneOffset
import java.util.UUID

/**
 * 감사 기록 테이블 audit_event (portal-app Flyway V2). 월 단위 파티션 audit_event_yYYYYmMM 이고 UTC 기준이다.
 * 파티션이 없을 때를 대비한 기본 파티션(audit_event_default)이 있다. 보관 기간이 지난 달 파티션을 통째로 지운다
 */
@Component
@AuthzPolicyEnabled
class JdbcAuditAdapter(
    private val jdbc: JdbcClient,
) : AuditOutPort {
    override fun record(entry: AuditEntry) {
        jdbc
            .sql(
                """
                insert into audit_event (id, occurred_at, request_id, subject, username, action, resource, decision, matched, policy_revision)
                values (:id, :at, :requestId, :subject, :username, :action, :resource, :decision, :matched, :revision)
                """.trimIndent(),
            ).param("id", UUID.randomUUID())
            .param("at", Timestamp.from(entry.occurredAt))
            .param("requestId", entry.requestId)
            .param("subject", entry.subject)
            .param("username", entry.username)
            .param("action", entry.action)
            .param("resource", entry.resource)
            .param("decision", entry.decision)
            .param("matched", entry.matched.joinToString(",").take(MAX_MATCHED))
            .param("revision", entry.policyRevision)
            .update()
    }

    override fun maintain(
        now: Instant,
        retentionMonths: Int,
    ) {
        val month = YearMonth.from(now.atZone(ZoneOffset.UTC))
        for (m in listOf(month, month.plusMonths(1))) {
            // 이름·경계는 날짜에서 만든 값이라 외부 입력이 없다
            jdbc
                .sql(
                    "create table if not exists ${name(m)} partition of audit_event " +
                        "for values from ('${m.atDay(1)}') to ('${m.plusMonths(1).atDay(1)}')",
                ).update()
        }
        val cutoff = month.minusMonths(retentionMonths.toLong())
        jdbc
            .sql(
                """
                select c.relname from pg_inherits i join pg_class c on c.oid = i.inhrelid join pg_class p on p.oid = i.inhparent
                where p.relname = 'audit_event' and c.relname ~ '^audit_event_y[0-9]{4}m[0-9]{2}$'
                """.trimIndent(),
            ).query(String::class.java)
            .list()
            .filterNotNull()
            .filter { YearMonth.of(it.substring(13, 17).toInt(), it.substring(18, 20).toInt()) < cutoff }
            .forEach { jdbc.sql("drop table if exists $it").update() }
    }

    private fun name(m: YearMonth) = "audit_event_y%04dm%02d".format(m.year, m.monthValue)

    private companion object {
        const val MAX_MATCHED = 500
    }
}
