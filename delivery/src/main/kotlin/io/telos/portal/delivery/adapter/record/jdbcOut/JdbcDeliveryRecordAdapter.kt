package io.telos.portal.delivery.adapter.record.jdbcOut

import io.telos.portal.delivery.DeliveryEnabled
import io.telos.portal.delivery.application.port.outbound.record.DeliveryRecordOutPort
import io.telos.portal.delivery.domain.model.AppName
import io.telos.portal.delivery.domain.model.BuildInfo
import io.telos.portal.delivery.domain.model.BuildResult
import io.telos.portal.delivery.domain.model.CommitSha
import io.telos.portal.delivery.domain.model.DeliveryCursor
import io.telos.portal.delivery.domain.model.DeliveryKey
import io.telos.portal.delivery.domain.model.DeliveryRecord
import io.telos.portal.delivery.domain.model.DeliveryScope
import io.telos.portal.delivery.domain.model.DeliveryStatus
import io.telos.portal.delivery.domain.model.EnvironmentId
import io.telos.portal.delivery.domain.model.GitOpsInfo
import io.telos.portal.delivery.domain.model.HealthStatus
import io.telos.portal.delivery.domain.model.ImageDigest
import io.telos.portal.delivery.domain.model.ImageInfo
import io.telos.portal.delivery.domain.model.SyncInfo
import io.telos.portal.delivery.domain.model.SyncStatus
import io.telos.portal.delivery.domain.model.TenantId
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Component
import java.sql.ResultSet
import java.sql.Types
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.util.UUID

/**
 * 배포 기록 테이블 delivery_record (portal-app Flyway V3, deployed_at 은 V4). 키 (tenant, app, environment, commit_sha, build_number) 는
 * 유일하다(V6, 빌드 번호 null 은 커밋마다 하나).
 * 목록은 (tenant, app, environment, first_seen_at desc, id desc) 색인을 타는 키셋 쪽 나누기다
 */
@Component
@DeliveryEnabled
class JdbcDeliveryRecordAdapter(
    private val jdbc: JdbcClient,
) : DeliveryRecordOutPort {
    override fun find(key: DeliveryKey): DeliveryRecord? =
        jdbc
            .sql(
                """
                select * from delivery_record where tenant = :tenant and app = :app and environment = :env and commit_sha = :sha
                and build_number is not distinct from :build
                """.trimIndent(),
            ).scope(key.scope)
            .param("sha", key.commitSha.value)
            .param("build", key.buildNumber, Types.BIGINT)
            .query { rs, _ -> map(rs) }
            .optional()
            .orElse(null)

    override fun latest(
        scope: DeliveryScope,
        commitSha: CommitSha,
    ): DeliveryRecord? =
        jdbc
            .sql(
                """
                select * from delivery_record where tenant = :tenant and app = :app and environment = :env and commit_sha = :sha
                order by build_number desc nulls last limit 1
                """.trimIndent(),
            ).scope(scope)
            .param("sha", commitSha.value)
            .query { rs, _ -> map(rs) }
            .optional()
            .orElse(null)

    override fun insert(record: DeliveryRecord): Boolean =
        jdbc
            .sql(
                """
                insert into delivery_record ($COLUMNS, first_seen_at, version)
                values ($VALUES, :firstSeenAt, :version)
                on conflict on constraint delivery_record_uk_key do nothing
                """.trimIndent(),
            ).fields(record)
            .param("firstSeenAt", ts(record.firstSeenAt), Types.TIMESTAMP_WITH_TIMEZONE)
            .param("version", record.version)
            .update() == 1

    override fun update(
        record: DeliveryRecord,
        expectedVersion: Long,
    ): Boolean =
        jdbc
            .sql(
                """
                update delivery_record set ($COLUMNS, version) = ($VALUES, version + 1)
                where id = :id and version = :expected
                """.trimIndent(),
            ).fields(record)
            .param("expected", expectedVersion)
            .update() == 1

    override fun purge(
        cutoff: Instant,
        keepDeployed: Int,
    ): Int =
        jdbc
            .sql(
                """
                delete from delivery_record where first_seen_at < :cutoff and id not in (
                  select id from (
                    select id, row_number() over (partition by tenant, app, environment order by first_seen_at desc, id desc) as rn
                    from delivery_record where status = 'DEPLOYED'
                  ) kept where kept.rn <= :keep
                )
                """.trimIndent(),
            ).param("cutoff", ts(cutoff), Types.TIMESTAMP_WITH_TIMEZONE)
            .param("keep", keepDeployed)
            .update()

    override fun list(
        scope: DeliveryScope,
        limit: Int,
        after: DeliveryCursor?,
    ): List<DeliveryRecord> {
        val position = if (after == null) "" else "and (first_seen_at, id) < (:afterAt, :afterId)"
        val spec =
            jdbc
                .sql(
                    """
                    select * from delivery_record where tenant = :tenant and app = :app and environment = :env $position
                    order by first_seen_at desc, id desc limit :limit
                    """.trimIndent(),
                ).scope(scope)
                .param("limit", limit)
        after?.let {
            spec.param("afterAt", ts(it.firstSeenAt), Types.TIMESTAMP_WITH_TIMEZONE).param("afterId", it.id)
        }
        return spec.query { rs, _ -> map(rs) }.list()
    }

    private fun JdbcClient.StatementSpec.scope(s: DeliveryScope) =
        param("tenant", s.tenant.value).param("app", s.app.value).param("env", s.environment.value)

    private fun JdbcClient.StatementSpec.fields(r: DeliveryRecord) =
        param("id", r.id)
            .param("tenant", r.key.scope.tenant.value)
            .param("app", r.key.scope.app.value)
            .param("env", r.key.scope.environment.value)
            .param("sha", r.key.commitSha.value)
            .param("status", r.status.name)
            // 키의 빌드 번호를 먼저 쓴다(빌드 관찰 없이 연 (커밋, 빌드) 기록도 키로 다시 찾을 수 있게)
            .param("buildNumber", r.key.buildNumber ?: r.build?.number, Types.BIGINT)
            .param("buildResult", r.build?.result?.name, Types.VARCHAR)
            .param("buildStartedAt", r.build?.startedAt?.let(::ts), Types.TIMESTAMP_WITH_TIMEZONE)
            .param("buildFinishedAt", r.build?.finishedAt?.let(::ts), Types.TIMESTAMP_WITH_TIMEZONE)
            .param("imageDigest", r.image?.digest?.value, Types.VARCHAR)
            .param("imageSigned", r.image?.signed, Types.BOOLEAN)
            .param("gitopsRevision", r.gitops?.revision?.value, Types.VARCHAR)
            .param("gitopsAppliedAt", r.gitops?.appliedAt?.let(::ts), Types.TIMESTAMP_WITH_TIMEZONE)
            .param("syncRevision", r.sync?.revision?.value, Types.VARCHAR)
            .param("syncStatus", r.sync?.sync?.name, Types.VARCHAR)
            .param("healthStatus", r.sync?.health?.name, Types.VARCHAR)
            .param("syncObservedAt", r.sync?.observedAt?.let(::ts), Types.TIMESTAMP_WITH_TIMEZONE)
            .param("deployedAt", r.deployedAt?.let(::ts), Types.TIMESTAMP_WITH_TIMEZONE)
            .param("updatedAt", ts(r.updatedAt), Types.TIMESTAMP_WITH_TIMEZONE)

    private fun map(rs: ResultSet): DeliveryRecord {
        val scope =
            DeliveryScope(TenantId(rs.getString("tenant")), AppName(rs.getString("app")), EnvironmentId(rs.getString("environment")))
        val buildNumber = rs.getLong("build_number").takeUnless { rs.wasNull() }
        return DeliveryRecord.restore(
            id = rs.getObject("id", UUID::class.java),
            key = DeliveryKey(scope, CommitSha(rs.getString("commit_sha")), buildNumber),
            status = DeliveryStatus.valueOf(rs.getString("status")),
            build =
                buildNumber?.let {
                    BuildInfo(
                        it,
                        rs.getString("build_result")?.let(BuildResult::valueOf),
                        rs.instant("build_started_at"),
                        rs.instant("build_finished_at"),
                    )
                },
            image =
                rs.getString("image_digest")?.let {
                    ImageInfo(ImageDigest(it), rs.getBoolean("image_signed").takeUnless { rs.wasNull() })
                },
            gitops = rs.getString("gitops_revision")?.let { GitOpsInfo(CommitSha(it), rs.instant("gitops_applied_at")!!) },
            sync =
                rs.getString("sync_revision")?.let {
                    SyncInfo(
                        CommitSha(it),
                        SyncStatus.valueOf(rs.getString("sync_status")),
                        HealthStatus.valueOf(rs.getString("health_status")),
                        rs.instant("sync_observed_at")!!,
                    )
                },
            deployedAt = rs.instant("deployed_at"),
            firstSeenAt = rs.instant("first_seen_at")!!,
            updatedAt = rs.instant("updated_at")!!,
            version = rs.getLong("version"),
        )
    }

    private fun ResultSet.instant(column: String): Instant? = getObject(column, OffsetDateTime::class.java)?.toInstant()

    private fun ts(at: Instant): OffsetDateTime = OffsetDateTime.ofInstant(at, ZoneOffset.UTC)

    private companion object {
        // 갱신하는 열 (키·first_seen_at 은 insert 에서만 쓴다. 키 열은 update 에서 같은 값으로 덮인다)
        const val COLUMNS =
            "id, tenant, app, environment, commit_sha, status, build_number, build_result, build_started_at, build_finished_at, " +
                "image_digest, image_signed, gitops_revision, gitops_applied_at, sync_revision, sync_status, health_status, " +
                "sync_observed_at, deployed_at, updated_at"
        const val VALUES =
            ":id, :tenant, :app, :env, :sha, :status, :buildNumber, :buildResult, :buildStartedAt, :buildFinishedAt, " +
                ":imageDigest, :imageSigned, :gitopsRevision, :gitopsAppliedAt, :syncRevision, :syncStatus, :healthStatus, " +
                ":syncObservedAt, :deployedAt, :updatedAt"
    }
}
