package io.telos.portal.runtime.domain.model

import io.telos.portal.runtime.domain.exception.InvalidIdentifierException

/** RFC 1123 라벨 (63자) */
private val LABEL = Regex("^[a-z0-9]([-a-z0-9]{0,61}[a-z0-9])?$")

/** 테넌트(팀) ID: RFC 1123 라벨, 42자 이하. 빌드 네임스페이스 telos-build-<id> 차트 제한과 테넌트 파일 스키마에 맞춘다 (ADR 0008, ADR 0032) */
private val TENANT_ID = Regex("^[a-z0-9]([-a-z0-9]{0,40}[a-z0-9])?$")

/** RFC 1123 subdomain (Pod 이름, 253자) */
private val SUBDOMAIN = Regex("^[a-z0-9]([-a-z0-9.]{0,251}[a-z0-9])?$")

private fun requireMatch(
    kind: String,
    pattern: Regex,
    value: String,
) {
    if (!pattern.matches(value)) throw InvalidIdentifierException("$kind 형식이 아닙니다 (길이 ${value.length})")
}

@JvmInline
value class TenantId(
    val value: String,
) {
    init {
        requireMatch("테넌트 ID", TENANT_ID, value)
    }

    override fun toString(): String = value
}

@JvmInline
value class AppName(
    val value: String,
) {
    init {
        requireMatch("앱 이름", LABEL, value)
    }

    override fun toString(): String = value
}

/** 배포 환경 = 대상 클러스터 CLUSTER_ID */
@JvmInline
value class EnvironmentId(
    val value: String,
) {
    init {
        requireMatch("환경 ID", LABEL, value)
    }

    override fun toString(): String = value
}

@JvmInline
value class PodName(
    val value: String,
) {
    init {
        requireMatch("Pod 이름", SUBDOMAIN, value)
    }

    override fun toString(): String = value
}

@JvmInline
value class ContainerName(
    val value: String,
) {
    init {
        requireMatch("컨테이너 이름", LABEL, value)
    }

    override fun toString(): String = value
}

/**
 * 런타임 조회 범위: 한 팀의 한 앱의 한 환경. 네임스페이스는 app-<tenant>-<app> 이다 (ADR 0008).
 * 포털은 이 네임스페이스 밖을 조회하지 않는다(대상 클러스터 RBAC 도 이 네임스페이스만 연다, design.md §3.13.6)
 */
data class RuntimeScope(
    val tenant: TenantId,
    val app: AppName,
    val environment: EnvironmentId,
) {
    val namespace: String = "app-$tenant-$app".also { requireMatch("앱 네임스페이스", LABEL, it) }
}
