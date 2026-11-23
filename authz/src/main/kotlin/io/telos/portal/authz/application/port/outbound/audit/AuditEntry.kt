package io.telos.portal.authz.application.port.outbound.audit

import java.time.Instant

data class AuditEntry(
    val occurredAt: Instant,
    val requestId: String,
    val subject: String,
    val username: String,
    val action: String,
    val resource: String,
    /** ALLOW, EXPLICIT_DENY, NO_MATCHING_POLICY, OTHER_TEAM, NO_POLICY, INVALID */
    val decision: String,
    /** 일치한 정책 출처. 응답에는 넣지 않는다 */
    val matched: List<String>,
    val policyRevision: String?,
)
