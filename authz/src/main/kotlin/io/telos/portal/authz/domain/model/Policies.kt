package io.telos.portal.authz.domain.model

/** 정책 원본 telos-gitops/iam (design.md §3.13.4). 적재·검증은 application 이, 파일 읽기는 어댑터가 한다 */
enum class Effect { ALLOW, DENY }

data class Statement(
    val effect: Effect,
    val actions: List<ActionPattern>,
    val resources: List<TrnPattern>,
    /** CEL 조건. 없으면 항상 참 */
    val condition: String? = null,
)

/** 계층 역할 (viewer ⊂ developer ⊂ release-manager ⊂ team-admin). Deny 를 두지 않는다 (상위 역할로 물려 올라가기 때문) */
data class Role(
    val name: String,
    val inherits: String?,
    val statements: List<Statement>,
)

/** 팀이 바인딩에 따로 거는 제한 정책. Deny 를 쓸 수 있다 */
data class Policy(
    val name: String,
    val statements: List<Statement>,
)

enum class SubjectKind { GROUP, USER }

data class Subject(
    val kind: SubjectKind,
    val name: String,
)

data class Grant(
    val role: String?,
    val policies: List<String>,
    val subjects: List<Subject>,
)

/**
 * 바인딩 파일 하나. tenant 가 있으면 그 팀 리소스에만 적용되고, 그 팀 소속(Keycloak tenant-<id> 그룹)이어야 적용된다.
 * tenant 가 없으면 플랫폼 바인딩이다(운영자 그룹 → platform-operator)
 */
data class Binding(
    val name: String,
    val tenant: TenantId?,
    val grants: List<Grant>,
)

data class PolicySet(
    /** 정책 원본 내용 해시 (ConfigMap 동기화본이라 커밋 SHA 대신 쓴다, 5-5 P3 결정) */
    val revision: String,
    val roles: Map<String, Role>,
    val policies: Map<String, Policy>,
    val bindings: List<Binding>,
)

enum class DecisionReason {
    ALLOW,
    EXPLICIT_DENY,
    NO_MATCHING_POLICY,

    /** 다른 팀 리소스. API 는 존재를 알리지 않도록 404 로 답한다 */
    OTHER_TEAM,

    /** 정책을 한 번도 읽지 못했다 (fail closed) */
    NO_POLICY,
}

data class Decision(
    val reason: DecisionReason,
    /** 일치한 출처 (role:<이름>, policy:<이름>). 감사 기록에만 쓰고 응답에 넣지 않는다 */
    val matched: List<String> = emptyList(),
) {
    val allowed: Boolean get() = reason == DecisionReason.ALLOW
}
