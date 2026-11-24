package io.telos.portal.authz.adapter.common.schedule

import io.telos.portal.authz.AuthzPolicyEnabled
import io.telos.portal.authz.application.port.outbound.audit.AuditOutPort
import io.telos.portal.authz.application.service.support.PolicyStore
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Value
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import java.time.Instant

/**
 * 정책 재적재와 감사 파티션 정리 (5-5 P3). 기동 때 한 번 읽고 30초마다 다시 읽는다(ConfigMap 갱신은 1분 안쪽이다).
 * 감사 파티션은 기동 때와 하루마다 맞춘다 (design.md §3.13.9: 1년 보관)
 */
@Component
@AuthzPolicyEnabled
class PolicyReloader(
    private val store: PolicyStore,
    private val audit: AuditOutPort,
    @param:Value("\${telos.portal.authz.audit-retention-months:12}") private val retentionMonths: Int,
) {
    init {
        reload()
    }

    @Scheduled(fixedDelayString = "\${telos.portal.authz.reload-interval:30s}")
    fun reload() {
        val r = store.reload()
        when {
            r.changed -> log.info("정책 적재 revision={}", r.revision)
            r.errors.isNotEmpty() ->
                log.warn(
                    "정책 적재 거부 keptRevision={} errors={}",
                    r.revision ?: NONE,
                    r.errors.joinToString("; ").take(MAX_LOG),
                )
        }
    }

    @Scheduled(initialDelay = 0, fixedDelayString = "P1D")
    fun maintainAudit() = audit.maintain(Instant.now(), retentionMonths)

    private companion object {
        val log = LoggerFactory.getLogger(PolicyReloader::class.java)
        const val NONE = "none"
        const val MAX_LOG = 500
    }
}
