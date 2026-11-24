package io.telos.portal.authz.domain.model

import io.telos.portal.authz.domain.exception.InvalidResourceException

/**
 * 테넌트(팀) ID. RFC 1123 라벨, 63자 이하 (ADR 0008). Keycloak 팀 그룹 이름은 tenant-<id> 다 (프로비저너 IDENTITY 단계).
 * 만들 때 검사한다. 형식이 틀리면 InvalidResourceException
 */
@JvmInline
value class TenantId(
    val value: String,
) {
    init {
        if (!PATTERN.matches(value)) throw InvalidResourceException("팀 ID 형식이 아니다 (길이 ${value.length})")
    }

    override fun toString(): String = value

    companion object {
        private val PATTERN = Regex("^[a-z0-9]([-a-z0-9]{0,61}[a-z0-9])?$")

        /** 형식이 맞으면 TenantId, 아니면 null. 그룹 이름은 외부 입력이라 예외 대신 걸러 낸다 */
        fun parseOrNull(value: String): TenantId? = if (PATTERN.matches(value)) TenantId(value) else null
    }
}

/** 플랫폼 운영자 그룹에서 오는 역할 (design.md §3.13.8, ADR 0017). 팀 역할(viewer~team-admin)은 정책 바인딩에서 온다(P3) */
enum class PlatformRole {
    VIEWER,
    OPERATOR,
}
