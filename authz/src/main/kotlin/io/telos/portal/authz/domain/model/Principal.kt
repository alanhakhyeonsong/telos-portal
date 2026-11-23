package io.telos.portal.authz.domain.model

/**
 * 로그인한 사용자. 포털이 판단에 쓰는 것은 subject 와 팀·플랫폼 역할뿐이다.
 * 토큰 원문은 담지 않는다 (BFF: 토큰은 portal-api 세션에만 있다, design.md §3.11.5).
 */
data class Principal(
    val subject: String,
    val username: String,
    val teams: List<TenantId>,
    val platformRoles: Set<PlatformRole>,
    /** 바인딩 subject(Group) 대조용 그룹 이름 (앞의 / 를 뗀 값) */
    val groups: Set<String> = emptySet(),
)
