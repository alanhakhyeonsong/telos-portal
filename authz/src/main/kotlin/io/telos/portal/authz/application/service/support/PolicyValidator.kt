package io.telos.portal.authz.application.service.support

import io.telos.portal.authz.AuthzPolicyEnabled
import io.telos.portal.authz.application.port.outbound.condition.ConditionOutPort
import io.telos.portal.authz.domain.model.Effect
import io.telos.portal.authz.domain.model.PolicySet
import io.telos.portal.authz.domain.model.Stages
import org.springframework.stereotype.Component

/**
 * 정책 원본 규칙 (5-5 P3). 하나라도 어기면 적재하지 않고 이전 정책을 유지한다.
 * - 계층 역할에는 Deny 가 없다 (상위 역할로 물려 올라가 상위 권한을 막는다, design.md §3.13.4)
 * - 상속 대상이 있고 순환이 없다
 * - 바인딩이 가리키는 역할·정책이 있다. 바인딩마다 subject 가 하나 이상이다
 * - 조건식이 CEL 로 컴파일된다
 * - 리소스 패턴의 환경 자리는 논리 환경 어휘(mgmt, alpha, beta, prod)나 * 다. 클러스터 ID(alpha-kr1 등)를 쓰면 프로필을 옮길 때 판정이 조용히 어긋난다 (ADR 0031)
 */
@Component
@AuthzPolicyEnabled
class PolicyValidator(
    private val conditions: ConditionOutPort,
) {
    fun errors(set: PolicySet): List<String> {
        val errors = mutableListOf<String>()
        for (r in set.roles.values) {
            if (r.statements.any { it.effect == Effect.DENY }) errors += "역할 ${r.name}: 계층 역할에는 Deny 를 둘 수 없다"
            if (r.inherits != null && r.inherits !in set.roles) errors += "역할 ${r.name}: 상속 대상 ${r.inherits} 이 없다"
            val seen = mutableSetOf(r.name)
            var cur = r.inherits
            while (cur != null) {
                if (!seen.add(cur)) {
                    errors += "역할 ${r.name}: 상속 순환"
                    break
                }
                cur = set.roles[cur]?.inherits
            }
        }
        for (b in set.bindings) {
            for (g in b.grants) {
                if (g.role == null && g.policies.isEmpty()) errors += "바인딩 ${b.name}: 역할이나 정책이 없는 항목"
                if (g.role != null && g.role !in set.roles) errors += "바인딩 ${b.name}: 역할 ${g.role} 이 없다"
                g.policies.filter { it !in set.policies }.forEach { errors += "바인딩 ${b.name}: 정책 $it 이 없다" }
                if (g.subjects.isEmpty()) errors += "바인딩 ${b.name}: subject 가 없다"
            }
        }
        val statements = set.roles.values.flatMap { it.statements } + set.policies.values.flatMap { it.statements }
        statements
            .flatMap { it.resources }
            .filter { it.cluster != "*" && it.cluster !in Stages.VOCABULARY }
            .forEach { errors += "리소스 $it: 환경 자리는 ${Stages.VOCABULARY} 나 * 여야 한다 (ADR 0031)" }
        statements.mapNotNull { st -> st.condition?.let { c -> conditions.check(c)?.let { "조건식 오류: $it" } } }.forEach { errors += it }
        return errors.distinct()
    }
}
