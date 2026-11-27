package io.telos.portal.observe.adapter.alert.jdbcOut

import io.telos.portal.observe.ObserveEnabled
import io.telos.portal.observe.application.port.outbound.alert.AlertStoreOutPort
import io.telos.portal.observe.domain.model.Alert
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Component
import java.sql.Types
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneOffset

/**
 * 알림 테이블 observe_alert (portal-app Flyway V5). 키 (fingerprint, starts_at) 로 멱등 upsert 한다.
 * 처음 받은 시각(first_received_at)은 넣을 때만, 마지막으로 받은 시각(received_at)은 매번 쓴다
 */
@Component
@ObserveEnabled
class JdbcAlertStoreAdapter(
    private val jdbc: JdbcClient,
) : AlertStoreOutPort {
    // 묶음은 Alertmanager 한 번 전송(256 KiB 상한)이라 작다. 행마다 한 문장이다
    override fun upsert(
        alerts: List<Alert>,
        receivedAt: Instant,
    ): Int =
        alerts.sumOf { a ->
            jdbc
                .sql(UPSERT)
                .param("fingerprint", a.key.fingerprint)
                .param("startsAt", ts(a.key.startsAt), Types.TIMESTAMP_WITH_TIMEZONE)
                .param("endsAt", a.endsAt?.let(::ts), Types.TIMESTAMP_WITH_TIMEZONE)
                .param("status", a.status.name)
                .param("alertname", a.alertname)
                .param("severity", a.severity, Types.VARCHAR)
                .param("cluster", a.cluster, Types.VARCHAR)
                .param("namespace", a.namespace, Types.VARCHAR)
                .param("job", a.job, Types.VARCHAR)
                .param("pod", a.pod, Types.VARCHAR)
                .param("summary", a.summary, Types.VARCHAR)
                .param("receivedAt", ts(receivedAt), Types.TIMESTAMP_WITH_TIMEZONE)
                .update()
        }

    override fun purge(cutoff: Instant): Int =
        jdbc
            .sql("delete from observe_alert where received_at < :cutoff")
            .param("cutoff", ts(cutoff), Types.TIMESTAMP_WITH_TIMEZONE)
            .update()

    private fun ts(at: Instant): OffsetDateTime = OffsetDateTime.ofInstant(at, ZoneOffset.UTC)

    private companion object {
        val UPSERT =
            """
            insert into observe_alert (fingerprint, starts_at, ends_at, status, alertname, severity, cluster, namespace, job, pod, summary,
                                       first_received_at, received_at)
            values (:fingerprint, :startsAt, :endsAt, :status, :alertname, :severity, :cluster, :namespace, :job, :pod, :summary,
                    :receivedAt, :receivedAt)
            on conflict (fingerprint, starts_at) do update set
              ends_at = excluded.ends_at, status = excluded.status, alertname = excluded.alertname, severity = excluded.severity,
              cluster = excluded.cluster, namespace = excluded.namespace, job = excluded.job, pod = excluded.pod,
              summary = excluded.summary, received_at = excluded.received_at
            """.trimIndent()
    }
}
