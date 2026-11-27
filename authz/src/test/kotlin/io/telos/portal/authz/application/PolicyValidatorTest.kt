package io.telos.portal.authz.application

import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.shouldBe
import io.telos.portal.authz.application.service.support.PolicyValidator
import io.telos.portal.authz.application.support.FakeConditions
import io.telos.portal.authz.application.support.PolicyFixtures
import io.telos.portal.authz.domain.model.ActionPattern
import io.telos.portal.authz.domain.model.Effect
import io.telos.portal.authz.domain.model.Grant
import io.telos.portal.authz.domain.model.Role
import io.telos.portal.authz.domain.model.Statement
import io.telos.portal.authz.domain.model.Subject
import io.telos.portal.authz.domain.model.SubjectKind
import io.telos.portal.authz.domain.model.TrnPattern
import org.junit.jupiter.api.Test

class PolicyValidatorTest {
    private val validator = PolicyValidator(FakeConditions)
    private val base = PolicyFixtures.set()

    @Test
    fun `첫 판 정책은 규칙에 맞는다`() {
        validator.errors(base).shouldBeEmpty()
    }

    @Test
    fun `계층 역할의 Deny, 없는 상속 대상, 상속 순환을 거부한다`() {
        val denyStmt = Statement(Effect.DENY, listOf(ActionPattern.parse("*")), listOf(TrnPattern.parse("trn:telos:*:*:*/*")))
        val roles =
            base.roles +
                mapOf(
                    "bad-deny" to Role("bad-deny", null, listOf(denyStmt)),
                    "orphan" to Role("orphan", "nope", emptyList()),
                    "a" to Role("a", "b", emptyList()),
                    "b" to Role("b", "a", emptyList()),
                )
        val errors = validator.errors(base.copy(roles = roles))
        errors shouldContain "역할 bad-deny: 계층 역할에는 Deny 를 둘 수 없다"
        errors shouldContain "역할 orphan: 상속 대상 nope 이 없다"
        errors shouldContain "역할 a: 상속 순환"
    }

    @Test
    fun `바인딩의 없는 역할·정책, subject 없음, 조건식 문법 오류를 거부한다`() {
        val set =
            PolicyFixtures.set(
                extraPolicies = listOf(PolicyFixtures.allowPolicy("cond", listOf("build:Run"), listOf("trn:telos:*:*:app/*"), "bad")),
                extraGrants =
                    listOf(
                        Grant("ghost", listOf("missing"), listOf(Subject(SubjectKind.USER, "x"))),
                        Grant("viewer", emptyList(), emptyList()),
                    ),
            )
        val errors = validator.errors(set)
        errors shouldContain "바인딩 team-a: 역할 ghost 이 없다"
        errors shouldContain "바인딩 team-a: 정책 missing 이 없다"
        errors shouldContain "바인딩 team-a: subject 가 없다"
        errors shouldContain "조건식 오류: 문법 오류"
    }

    @Test
    fun `리소스 패턴의 환경 자리에 클러스터 ID 를 쓰면 거부한다 (ADR 0031)`() {
        val set =
            PolicyFixtures.set(
                extraPolicies =
                    listOf(
                        PolicyFixtures.allowPolicy("kr1", listOf("deploy:Rollback"), listOf("trn:telos:alpha-kr1:*:app/*")),
                        PolicyFixtures.allowPolicy(
                            "ok",
                            listOf("deploy:Rollback"),
                            listOf("trn:telos:mgmt:*:app/*", "trn:telos:*:*:app/*"),
                        ),
                    ),
            )
        validator.errors(set) shouldBe listOf("리소스 trn:telos:alpha-kr1:*:app/*: 환경 자리는 [mgmt, alpha, beta, prod] 나 * 여야 한다 (ADR 0031)")
    }
}
