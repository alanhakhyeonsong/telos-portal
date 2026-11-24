package io.telos.portal.authz.application.port.inbound.members

import io.telos.portal.authz.domain.model.SubjectKind

data class TeamMembersResult(
    val policyRevision: String?,
    /** 바인딩 대상이 팀 리소스에 적용되려면 이 Keycloak 그룹에 속해야 한다 (tenant-<팀>) */
    val teamGroup: String,
    /** 역할이 높은 대상부터 (같으면 그룹 먼저, 이름 순) */
    val members: List<MemberResult>,
    /** 팀 역할 계층. 높은 역할부터, 계층 밖 역할은 뒤 */
    val roles: List<RoleResult>,
)

/** 바인딩 대상 하나. 같은 대상이 여러 바인딩에 있으면 역할·제한 정책을 모은다 */
data class MemberResult(
    val kind: SubjectKind,
    val name: String,
    /** 대상에 건 역할 (높은 것부터) */
    val roles: List<String>,
    /** 대상에 함께 건 제한 정책 이름 */
    val policies: List<String>,
)

data class RoleResult(
    val name: String,
    /** 바로 아래 역할 (viewer 는 null) */
    val inherits: String?,
)
