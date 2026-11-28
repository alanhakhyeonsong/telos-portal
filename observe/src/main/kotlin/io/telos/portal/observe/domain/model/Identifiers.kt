package io.telos.portal.observe.domain.model

import io.telos.portal.observe.domain.exception.InvalidFilterException
import io.telos.portal.observe.domain.exception.InvalidIdentifierException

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

/** 배포 환경 = 클러스터 CLUSTER_ID. 관측 데이터의 cluster 라벨 값과 같다 */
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

/** 소스 커밋 (소문자 16진수 40자) */
@JvmInline
value class CommitSha(
    val value: String,
) {
    init {
        requireMatch("커밋", Regex("^[0-9a-f]{40}$"), value)
    }

    override fun toString(): String = value
}

/** W3C 트레이스 ID (소문자 16진수 32자, 모두 0 은 아니다). 형식이 틀리면 INVALID_FILTER */
@JvmInline
value class TraceId(
    val value: String,
) {
    init {
        if (!FORMAT.matches(value) || value == "0".repeat(LENGTH)) {
            throw io.telos.portal.observe.domain.exception
                .InvalidFilterException("traceId 는 소문자 16진수 32자입니다")
        }
    }

    override fun toString(): String = value

    private companion object {
        const val LENGTH = 32
        val FORMAT = Regex("^[0-9a-f]{32}$")
    }
}

/**
 * 관측 조회 범위: 한 팀의 한 앱의 한 환경. 서버가 붙이는 범위 라벨은 cluster=<환경>, namespace=app-<tenant>-<app> 이다 (ADR 0008).
 * 사용자는 이 범위 밖을 지정할 수 없다(질의문을 받지 않는다)
 */
data class ObserveScope(
    val tenant: TenantId,
    val app: AppName,
    val environment: EnvironmentId,
) {
    val namespace: String = "app-$tenant-$app".also { requireMatch("앱 네임스페이스", LABEL, it) }
}
