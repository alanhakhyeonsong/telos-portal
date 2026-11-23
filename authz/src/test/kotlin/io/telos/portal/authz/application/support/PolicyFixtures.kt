package io.telos.portal.authz.application.support

import io.telos.portal.authz.application.port.outbound.condition.ConditionInput
import io.telos.portal.authz.application.port.outbound.condition.ConditionOutPort
import io.telos.portal.authz.domain.model.ActionPattern
import io.telos.portal.authz.domain.model.Binding
import io.telos.portal.authz.domain.model.Effect
import io.telos.portal.authz.domain.model.Grant
import io.telos.portal.authz.domain.model.PlatformRole
import io.telos.portal.authz.domain.model.Policy
import io.telos.portal.authz.domain.model.PolicySet
import io.telos.portal.authz.domain.model.Principal
import io.telos.portal.authz.domain.model.Role
import io.telos.portal.authz.domain.model.Statement
import io.telos.portal.authz.domain.model.Subject
import io.telos.portal.authz.domain.model.SubjectKind
import io.telos.portal.authz.domain.model.TenantId
import io.telos.portal.authz.domain.model.TrnPattern

/** 시험용 조건식: "true", "false" 는 값 그대로, "error" 는 평가 오류, "bad" 는 문법 오류 */
object FakeConditions : ConditionOutPort {
    override fun check(expression: String) = if (expression == "bad") "문법 오류" else null

    override fun evaluate(
        expression: String,
        input: ConditionInput,
    ): Boolean =
        when (expression) {
            "true" -> true
            "false" -> false
            "username == dev" -> input.principal["username"] == "dev"
            else -> error("평가 오류")
        }
}

/** telos-gitops/iam 첫 판(D5)과 같은 역할 정의 (design.md §3.13.5 역할별 허용 표) */
object PolicyFixtures {
    private fun allow(
        actions: List<String>,
        resources: List<String>,
        condition: String? = null,
    ) = Statement(Effect.ALLOW, actions.map(ActionPattern::parse), resources.map(TrnPattern::parse), condition)

    private fun deny(
        actions: List<String>,
        resources: List<String>,
        condition: String? = null,
    ) = Statement(Effect.DENY, actions.map(ActionPattern::parse), resources.map(TrnPattern::parse), condition)

    val roles =
        listOf(
            Role("viewer", null, listOf(allow(listOf("*:Read"), listOf("trn:telos:*:*:*/*")))),
            Role(
                "developer",
                "viewer",
                listOf(
                    allow(listOf("build:Run", "build:Cancel", "runtime:ReadLogs", "observe:*"), listOf("trn:telos:*:*:app/*")),
                    allow(listOf("deploy:Rollback"), listOf("trn:telos:alpha:*:app/*", "trn:telos:beta:*:app/*")),
                ),
            ),
            Role(
                "release-manager",
                "developer",
                listOf(
                    allow(listOf("deploy:Promote"), listOf("trn:telos:*:*:app/*")),
                    allow(listOf("deploy:Rollback"), listOf("trn:telos:prod:*:app/*")),
                ),
            ),
            Role(
                "team-admin",
                "release-manager",
                listOf(
                    allow(listOf("iam:ManageBinding"), listOf("trn:telos:*:*:iam/*")),
                    allow(listOf("repo:Connect"), listOf("trn:telos:mgmt:*:app/*")),
                ),
            ),
            Role("platform-operator", null, listOf(allow(listOf("platform:*"), listOf("trn:telos:*:*:platform/*")))),
        ).associateBy { it.name }

    fun set(
        extraPolicies: List<Policy> = emptyList(),
        extraGrants: List<Grant> = emptyList(),
    ) = PolicySet(
        revision = "test",
        roles = roles,
        policies = extraPolicies.associateBy { it.name },
        bindings =
            listOf(
                Binding(
                    "team-a",
                    TenantId("team-a"),
                    listOf(
                        Grant("viewer", emptyList(), listOf(Subject(SubjectKind.GROUP, "tenant-team-a"))),
                        Grant("developer", emptyList(), listOf(Subject(SubjectKind.USER, "dev"))),
                        Grant("release-manager", emptyList(), listOf(Subject(SubjectKind.USER, "rm"))),
                        Grant("team-admin", emptyList(), listOf(Subject(SubjectKind.USER, "admin"))),
                    ) + extraGrants,
                ),
                Binding(
                    "team-b",
                    TenantId("team-b"),
                    listOf(Grant("developer", emptyList(), listOf(Subject(SubjectKind.USER, "outsider")))),
                ),
                Binding(
                    "platform",
                    null,
                    listOf(Grant("platform-operator", emptyList(), listOf(Subject(SubjectKind.GROUP, "telos-operators")))),
                ),
            ),
    )

    fun user(
        name: String,
        vararg teams: String,
        operator: Boolean = false,
    ) = Principal(
        subject = "sub-$name",
        username = name,
        teams = teams.map(::TenantId),
        platformRoles = if (operator) setOf(PlatformRole.OPERATOR) else emptySet(),
        groups = teams.map { "tenant-$it" }.toSet() + (if (operator) setOf("telos-operators") else emptySet()),
    )

    fun deny(
        name: String,
        actions: List<String>,
        resources: List<String>,
        condition: String? = null,
    ) = Policy(name, listOf(deny(actions, resources, condition)))

    fun allowPolicy(
        name: String,
        actions: List<String>,
        resources: List<String>,
        condition: String? = null,
    ) = Policy(name, listOf(allow(actions, resources, condition)))
}
