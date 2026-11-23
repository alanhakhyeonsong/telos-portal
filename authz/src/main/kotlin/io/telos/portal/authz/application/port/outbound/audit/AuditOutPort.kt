package io.telos.portal.authz.application.port.outbound.audit

import java.time.Instant

/** 감사 기록 (design.md §3.13.9: 포털 DB, 1년 보관) */
interface AuditOutPort {
    fun record(entry: AuditEntry)

    /** now 가 속한 달과 다음 달 파티션을 만들고, retentionMonths 보다 오래된 달을 지운다 */
    fun maintain(
        now: Instant,
        retentionMonths: Int,
    )
}
