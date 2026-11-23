package io.telos.portal.authz.application.service.support

import io.telos.portal.authz.AuthzPolicyEnabled
import io.telos.portal.authz.application.port.outbound.condition.ConditionInput
import io.telos.portal.authz.application.port.outbound.condition.ConditionOutPort
import io.telos.portal.authz.domain.model.Action
import io.telos.portal.authz.domain.model.ActionCatalog
import io.telos.portal.authz.domain.model.Binding
import io.telos.portal.authz.domain.model.Decision
import io.telos.portal.authz.domain.model.DecisionReason
import io.telos.portal.authz.domain.model.Effect
import io.telos.portal.authz.domain.model.Grant
import io.telos.portal.authz.domain.model.PlatformRole
import io.telos.portal.authz.domain.model.PolicySet
import io.telos.portal.authz.domain.model.Principal
import io.telos.portal.authz.domain.model.Statement
import io.telos.portal.authz.domain.model.SubjectKind
import io.telos.portal.authz.domain.model.Trn
import org.springframework.stereotype.Component

/**
 * 인가 판정 (design.md §3.13.4·§3.13.5, 5-5 P3). 순서:
 * 1. 팀 리소스인데 사용자 팀이 아니고 플랫폼 운영자도 아니면 OTHER_TEAM (API 는 404)
 * 2. 사용자에게 걸린 바인딩을 모은다. 팀 바인딩은 그 팀 소속이어야 하고 그 팀 리소스에만 적용된다
 * 3. 역할은 상속을 펼치고, 바인딩의 제한 정책을 더한다
 * 4. 일치하는 Deny 가 있으면 거부, 없고 Allow 가 있으면 허용, 둘 다 없으면 거부
 * 조건식 평가 오류는 fail closed: Allow 는 맞지 않은 것으로, Deny 는 맞은 것으로 본다
 */
@Component
@AuthzPolicyEnabled
class PolicyEvaluator(
    private val conditions: ConditionOutPort,
) {
    fun evaluate(
        set: PolicySet,
        principal: Principal,
        action: Action,
        resource: Trn,
    ): Decision {
        val teams = principal.teams.map { it.value }.toSet()
        if (resource.isTeamResource && resource.team !in teams && PlatformRole.OPERATOR !in principal.platformRoles) {
            return Decision(DecisionReason.OTHER_TEAM)
        }
        val statements = applicableStatements(set, principal, teams, resource)
        val input by lazy { input(principal, action, resource) }
        val deny =
            statements.filter { (_, st) ->
                st.effect == Effect.DENY && matches(st, action, resource) && condition(st, input, onError = true)
            }
        if (deny.isNotEmpty()) return Decision(DecisionReason.EXPLICIT_DENY, deny.map { it.first }.distinct())
        val allow =
            statements.filter { (_, st) ->
                st.effect == Effect.ALLOW && matches(st, action, resource) && condition(st, input, onError = false)
            }
        return if (allow.isNotEmpty()) {
            Decision(DecisionReason.ALLOW, allow.map { it.first }.distinct())
        } else {
            Decision(DecisionReason.NO_MATCHING_POLICY)
        }
    }

    /**
     * 메뉴(제품) 계산 (design.md §3.13.5): 사용자에게 걸린 Allow 문장의 액션이 그 제품을 덮으면 true.
     * 팀 바인딩은 팀 리소스에만 적용되므로 platform 제품은 플랫폼 바인딩에서만 켜진다
     */
    fun products(
        set: PolicySet,
        principal: Principal,
    ): Map<String, Boolean> {
        val teams = principal.teams.map { it.value }.toSet()
        val allows =
            set.bindings
                .filter { b -> b.tenant == null || b.tenant.value in teams }
                .flatMap { b ->
                    b.grants
                        .filter { g -> subjectMatches(g, principal) }
                        .flatMap { g -> grantStatements(set, g) }
                        .filter { (_, st) -> st.effect == Effect.ALLOW }
                        .flatMap { (_, st) -> st.actions.map { (b.tenant == null) to it.product } }
                }
        return ActionCatalog.PRODUCTS.associateWith { product ->
            allows.any { (platformBinding, p) -> (p == "*" || p == product) && (product != PLATFORM_PRODUCT || platformBinding) }
        }
    }

    /** (출처, 문장). 출처는 role:<이름> 또는 policy:<이름> */
    private fun applicableStatements(
        set: PolicySet,
        principal: Principal,
        teams: Set<String>,
        resource: Trn,
    ): List<Pair<String, Statement>> =
        set.bindings
            .filter { appliesTo(it, teams, resource) }
            .flatMap { b -> b.grants.filter { g -> subjectMatches(g, principal) } }
            .flatMap { g -> grantStatements(set, g) }

    private fun appliesTo(
        b: Binding,
        teams: Set<String>,
        resource: Trn,
    ): Boolean {
        val tenant = b.tenant?.value ?: return true
        return tenant in teams && resource.team == tenant
    }

    private fun subjectMatches(
        g: Grant,
        p: Principal,
    ) = g.subjects.any {
        when (it.kind) {
            SubjectKind.GROUP -> it.name in p.groups
            SubjectKind.USER -> it.name == p.username
        }
    }

    private fun grantStatements(
        set: PolicySet,
        g: Grant,
    ): List<Pair<String, Statement>> {
        val fromRoles =
            generateSequence(g.role?.let { set.roles[it] }) { r -> r.inherits?.let { set.roles[it] } }
                .take(MAX_ROLE_DEPTH)
                .flatMap { r -> r.statements.map { "role:${r.name}" to it } }
                .toList()
        val fromPolicies = g.policies.mapNotNull { set.policies[it] }.flatMap { p -> p.statements.map { "policy:${p.name}" to it } }
        return fromRoles + fromPolicies
    }

    private fun matches(
        st: Statement,
        action: Action,
        resource: Trn,
    ) = st.actions.any { it.matches(action) } && st.resources.any { it.matches(resource) }

    private fun condition(
        st: Statement,
        input: ConditionInput,
        onError: Boolean,
    ): Boolean {
        val expr = st.condition ?: return true
        return try {
            conditions.evaluate(expr, input)
        } catch (
            @Suppress("TooGenericExceptionCaught") e: RuntimeException,
        ) {
            onError
        }
    }

    private fun input(
        p: Principal,
        a: Action,
        r: Trn,
    ) = ConditionInput(
        principal = mapOf("username" to p.username, "teams" to p.teams.map { it.value }, "groups" to p.groups.toList()),
        resource = mapOf("cluster" to r.cluster, "team" to r.team, "type" to r.type, "name" to r.name),
        action = mapOf("product" to a.product, "verb" to a.verb),
    )

    private companion object {
        const val MAX_ROLE_DEPTH = 16
        const val PLATFORM_PRODUCT = "platform"
    }
}
