package io.telos.portal.observe.adapter.delivery.jdbcOut

import io.telos.portal.observe.ObserveQueryEnabled
import io.telos.portal.observe.application.port.outbound.delivery.DeliveryTime
import io.telos.portal.observe.application.port.outbound.delivery.DeliveryTimeOutPort
import io.telos.portal.observe.domain.model.CommitSha
import io.telos.portal.observe.domain.model.ObserveScope
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Component
import java.time.OffsetDateTime

/**
 * 배포 시각 읽기 (포털 DB delivery_record.deployed_at, portal-app Flyway V4). 테이블 원본은 delivery 모듈이고 여기서는 읽기만 한다.
 * 모듈 사이 의존을 만들지 않으려고 delivery 의 포트를 부르지 않고 같은 DB 를 읽는다
 */
@Component
@ObserveQueryEnabled
class JdbcDeliveryTimeAdapter(
    private val jdbc: JdbcClient,
) : DeliveryTimeOutPort {
    override fun find(
        scope: ObserveScope,
        commit: CommitSha,
    ): DeliveryTime? =
        jdbc
            .sql(
                "select deployed_at from delivery_record where tenant = :tenant and app = :app and environment = :env and commit_sha = :sha",
            ).param("tenant", scope.tenant.value)
            .param("app", scope.app.value)
            .param("env", scope.environment.value)
            .param("sha", commit.value)
            .query { rs, _ -> DeliveryTime(rs.getObject("deployed_at", OffsetDateTime::class.java)?.toInstant()) }
            .optional()
            .orElse(null)
}
