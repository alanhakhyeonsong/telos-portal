package io.telos.portal.authz.application.service

import io.telos.portal.authz.AuthzPolicyEnabled
import io.telos.portal.authz.application.port.inbound.authorize.AuthorizeInPort
import io.telos.portal.authz.application.port.inbound.authorize.AuthorizeQuery
import io.telos.portal.authz.application.port.outbound.audit.AuditEntry
import io.telos.portal.authz.application.port.outbound.audit.AuditOutPort
import io.telos.portal.authz.application.service.support.PolicyEvaluator
import io.telos.portal.authz.application.service.support.PolicyStore
import io.telos.portal.authz.domain.exception.ForbiddenResourceException
import io.telos.portal.authz.domain.exception.InvalidResourceException
import io.telos.portal.authz.domain.exception.ResourceNotFoundException
import io.telos.portal.authz.domain.model.Action
import io.telos.portal.authz.domain.model.Decision
import io.telos.portal.authz.domain.model.DecisionReason
import io.telos.portal.authz.domain.model.Trn
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import java.time.Clock

/**
 * 요청마다의 인가 판정 (PEP 가 부른다, design.md §3.13.4). 판정은 모두 감사 기록에 남긴다(형식 오류 포함).
 * 정책을 한 번도 읽지 못했으면 NO_POLICY 로 거부한다(fail closed). 감사 기록 실패는 판정을 바꾸지 않는다
 */
@Service
@AuthzPolicyEnabled
class AuthorizeUseCase(
    private val store: PolicyStore,
    private val evaluator: PolicyEvaluator,
    private val audit: AuditOutPort,
    private val clock: Clock = Clock.systemUTC(),
) : AuthorizeInPort {
    override fun authorize(query: AuthorizeQuery): Decision {
        val set = store.current()
        val decision =
            try {
                val action = Action.parse(query.action)
                val resource = Trn.parse(query.resource)
                if (set == null) Decision(DecisionReason.NO_POLICY) else evaluator.evaluate(set, query.principal, action, resource)
            } catch (e: InvalidResourceException) {
                record(query, INVALID, emptyList(), set?.revision)
                throw e
            }
        record(query, decision.reason.name, decision.matched, set?.revision)
        return decision
    }

    override fun require(query: AuthorizeQuery) {
        val decision = authorize(query)
        when (decision.reason) {
            DecisionReason.ALLOW -> return
            DecisionReason.OTHER_TEAM -> throw ResourceNotFoundException()
            DecisionReason.EXPLICIT_DENY, DecisionReason.NO_MATCHING_POLICY, DecisionReason.NO_POLICY -> throw ForbiddenResourceException()
        }
    }

    private fun record(
        r: AuthorizeQuery,
        decision: String,
        matched: List<String>,
        revision: String?,
    ) {
        try {
            audit.record(
                AuditEntry(
                    occurredAt = clock.instant(),
                    requestId = r.requestId,
                    subject = r.principal.subject,
                    username = r.principal.username,
                    action = r.action.take(MAX_FIELD),
                    resource = r.resource.take(MAX_RESOURCE),
                    decision = decision,
                    matched = matched,
                    policyRevision = revision,
                ),
            )
        } catch (
            @Suppress("TooGenericExceptionCaught") e: RuntimeException,
        ) {
            log.warn("감사 기록 실패 requestId={} error={}", r.requestId, e.javaClass.simpleName)
        }
    }

    private companion object {
        val log = LoggerFactory.getLogger(AuthorizeUseCase::class.java)
        const val INVALID = "INVALID"
        const val MAX_FIELD = 80
        const val MAX_RESOURCE = 300
    }
}
