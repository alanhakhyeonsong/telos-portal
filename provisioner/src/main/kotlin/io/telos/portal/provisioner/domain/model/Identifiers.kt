package io.telos.portal.provisioner.domain.model

import io.telos.portal.provisioner.domain.exception.InvalidIdentifierException

/** RFC 1123 라벨: 소문자·숫자·하이픈, 처음과 끝은 영숫자, 63자 이하 (design.md §3.15.1). */
private val RFC1123_LABEL = Regex("^[a-z0-9]([-a-z0-9]*[a-z0-9])?$")
private const val LABEL_MAX_LENGTH = 63
private const val APP_NAMESPACE_PREFIX = "app-"

private fun requireLabel(
    kind: String,
    value: String,
) {
    if (value.length > LABEL_MAX_LENGTH || !RFC1123_LABEL.matches(value)) {
        throw InvalidIdentifierException("$kind 는 RFC 1123 라벨이어야 한다 (길이 ${value.length})")
    }
}

/** 테넌트 ID. 바꾸지 않는다 (design.md §3.15.1). */
@JvmInline
value class TenantId(
    val value: String,
) {
    init {
        requireLabel("테넌트 ID", value)
    }

    override fun toString(): String = value
}

/** 테넌트 안의 앱 이름. */
@JvmInline
value class AppName(
    val value: String,
) {
    init {
        requireLabel("앱 이름", value)
    }

    override fun toString(): String = value
}

/** 대상 클러스터의 앱 네임스페이스 이름 app-<tenant>-<app> (ADR 0008). 합친 이름도 라벨 길이 안이어야 한다. */
fun appNamespace(
    tenant: TenantId,
    app: AppName,
): String {
    val name = "$APP_NAMESPACE_PREFIX${tenant.value}-${app.value}"
    requireLabel("앱 네임스페이스", name)
    return name
}
