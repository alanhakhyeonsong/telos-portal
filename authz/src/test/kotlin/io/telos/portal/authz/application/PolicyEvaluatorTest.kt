package io.telos.portal.authz.application

import io.kotest.matchers.shouldBe
import io.telos.portal.authz.application.service.support.PolicyEvaluator
import io.telos.portal.authz.application.support.FakeConditions
import io.telos.portal.authz.application.support.PolicyFixtures
import io.telos.portal.authz.application.support.PolicyFixtures.user
import io.telos.portal.authz.domain.model.Action
import io.telos.portal.authz.domain.model.DecisionReason
import io.telos.portal.authz.domain.model.DecisionReason.ALLOW
import io.telos.portal.authz.domain.model.DecisionReason.EXPLICIT_DENY
import io.telos.portal.authz.domain.model.DecisionReason.NO_MATCHING_POLICY
import io.telos.portal.authz.domain.model.DecisionReason.OTHER_TEAM
import io.telos.portal.authz.domain.model.Grant
import io.telos.portal.authz.domain.model.PolicySet
import io.telos.portal.authz.domain.model.Principal
import io.telos.portal.authz.domain.model.Subject
import io.telos.portal.authz.domain.model.SubjectKind
import io.telos.portal.authz.domain.model.Trn
import org.junit.jupiter.api.Test

class PolicyEvaluatorTest {
    private val evaluator = PolicyEvaluator(FakeConditions)

    private fun decide(
        p: Principal,
        action: String,
        resource: String,
        set: PolicySet = PolicyFixtures.set(),
    ): DecisionReason = evaluator.evaluate(set, p, Action.parse(action), Trn.parse(resource)).reason

    private val viewer = user("viewer", "team-a")
    private val dev = user("dev", "team-a")
    private val rm = user("rm", "team-a")
    private val admin = user("admin", "team-a")
    private val outsider = user("outsider", "team-b")
    private val operator = user("op", operator = true)

    private fun app(
        env: String,
        team: String = "team-a",
    ) = "trn:telos:$env:$team:app/web"

    /** design.md §3.13.5 역할별 허용 표의 회귀 표 */
    @Test
    fun `역할 매트릭스`() {
        val cases =
            listOf(
                Triple("deploy:Read", app("alpha"), listOf(ALLOW, ALLOW, ALLOW, ALLOW)),
                Triple("runtime:Read", app("alpha"), listOf(ALLOW, ALLOW, ALLOW, ALLOW)),
                Triple("runtime:ReadLogs", app("alpha"), listOf(NO_MATCHING_POLICY, ALLOW, ALLOW, ALLOW)),
                Triple("build:Run", app("mgmt"), listOf(NO_MATCHING_POLICY, ALLOW, ALLOW, ALLOW)),
                Triple("build:Cancel", app("mgmt"), listOf(NO_MATCHING_POLICY, ALLOW, ALLOW, ALLOW)),
                Triple("deploy:Rollback", app("alpha"), listOf(NO_MATCHING_POLICY, ALLOW, ALLOW, ALLOW)),
                Triple("deploy:Rollback", app("beta"), listOf(NO_MATCHING_POLICY, ALLOW, ALLOW, ALLOW)),
                Triple("deploy:Rollback", app("prod"), listOf(NO_MATCHING_POLICY, NO_MATCHING_POLICY, ALLOW, ALLOW)),
                Triple("deploy:Promote", app("prod"), listOf(NO_MATCHING_POLICY, NO_MATCHING_POLICY, ALLOW, ALLOW)),
                Triple(
                    "repo:Connect",
                    "trn:telos:mgmt:team-a:app/new-app",
                    listOf(NO_MATCHING_POLICY, NO_MATCHING_POLICY, NO_MATCHING_POLICY, ALLOW),
                ),
                Triple("iam:Read", "trn:telos:mgmt:team-a:iam/members", listOf(ALLOW, ALLOW, ALLOW, ALLOW)),
                Triple(
                    "iam:ManageBinding",
                    "trn:telos:mgmt:team-a:iam/members",
                    listOf(NO_MATCHING_POLICY, NO_MATCHING_POLICY, NO_MATCHING_POLICY, ALLOW),
                ),
                Triple("console:Read", "trn:telos:mgmt:team-a:console/argocd", listOf(ALLOW, ALLOW, ALLOW, ALLOW)),
                Triple("platform:Reconcile", "trn:telos:mgmt:*:platform/tenants", List(4) { NO_MATCHING_POLICY }),
            )
        for ((action, resource, expected) in cases) {
            listOf(viewer, dev, rm, admin).map { decide(it, action, resource) } shouldBe expected
        }
    }

    @Test
    fun `다른 팀 리소스는 OTHER_TEAM (404)`() {
        decide(outsider, "deploy:Read", app("alpha")) shouldBe OTHER_TEAM
        decide(dev, "deploy:Read", app("alpha", "team-b")) shouldBe OTHER_TEAM
    }

    @Test
    fun `운영자는 플랫폼 액션만, 팀 리소스는 바인딩이 없으면 403 (404 가 아님)`() {
        decide(operator, "platform:Reconcile", "trn:telos:mgmt:*:platform/tenants") shouldBe ALLOW
        decide(operator, "deploy:Read", app("alpha")) shouldBe NO_MATCHING_POLICY
    }

    @Test
    fun `바인딩만 있고 팀 소속이 없으면 권한이 없다`() {
        val notMember = Principal("s", "dev", emptyList(), emptySet(), emptySet())
        decide(notMember, "deploy:Read", app("alpha")) shouldBe OTHER_TEAM
    }

    @Test
    fun `팀 바인딩은 그 팀 리소스에만 적용된다`() {
        val both = user("dev", "team-a", "team-b")
        decide(both, "build:Run", app("mgmt", "team-a")) shouldBe ALLOW
        decide(both, "build:Run", app("mgmt", "team-b")) shouldBe NO_MATCHING_POLICY
    }

    @Test
    fun `제한 정책의 Deny 가 상위 역할의 Allow 보다 우선한다`() {
        val set =
            PolicyFixtures.set(
                extraPolicies = listOf(PolicyFixtures.deny("no-prod-logs", listOf("runtime:ReadLogs"), listOf("trn:telos:prod:*:app/*"))),
                extraGrants = listOf(Grant(null, listOf("no-prod-logs"), listOf(Subject(SubjectKind.GROUP, "tenant-team-a")))),
            )
        decide(admin, "runtime:ReadLogs", app("prod"), set) shouldBe EXPLICIT_DENY
        decide(admin, "runtime:ReadLogs", app("alpha"), set) shouldBe ALLOW
    }

    @Test
    fun `조건식 - 참이면 적용, 평가 오류는 Allow 는 무시하고 Deny 는 적용한다 (fail closed)`() {
        fun withPolicy(
            name: String,
            cond: String,
            deny: Boolean,
        ) = PolicyFixtures.set(
            extraPolicies =
                listOf(
                    if (deny) {
                        PolicyFixtures.deny(name, listOf("build:Run"), listOf("trn:telos:*:*:app/*"), cond)
                    } else {
                        PolicyFixtures.allowPolicy(name, listOf("deploy:Promote"), listOf("trn:telos:*:*:app/*"), cond)
                    },
                ),
            extraGrants = listOf(Grant(null, listOf(name), listOf(Subject(SubjectKind.GROUP, "tenant-team-a")))),
        )
        decide(viewer, "deploy:Promote", app("beta"), withPolicy("p", "true", deny = false)) shouldBe ALLOW
        decide(viewer, "deploy:Promote", app("beta"), withPolicy("p", "false", deny = false)) shouldBe NO_MATCHING_POLICY
        decide(viewer, "deploy:Promote", app("beta"), withPolicy("p", "error", deny = false)) shouldBe NO_MATCHING_POLICY
        decide(dev, "build:Run", app("mgmt"), withPolicy("d", "error", deny = true)) shouldBe EXPLICIT_DENY
        decide(dev, "build:Run", app("mgmt"), withPolicy("d", "username == dev", deny = true)) shouldBe EXPLICIT_DENY
        decide(rm, "build:Run", app("mgmt"), withPolicy("d", "username == dev", deny = true)) shouldBe ALLOW
    }

    @Test
    fun `일치한 출처는 상속을 거친 역할 이름이다`() {
        val d = evaluator.evaluate(PolicyFixtures.set(), admin, Action.parse("deploy:Read"), Trn.parse(app("alpha")))
        d.matched.toSet() shouldBe setOf("role:viewer")
    }
}
