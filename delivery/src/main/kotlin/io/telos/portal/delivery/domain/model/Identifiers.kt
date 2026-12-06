package io.telos.portal.delivery.domain.model

import io.telos.portal.delivery.domain.exception.InvalidIdentifierException

/** RFC 1123 라벨: 소문자·숫자·하이픈, 처음과 끝은 영숫자, 63자 이하 (ADR 0008) */
private val RFC1123_LABEL = Regex("^[a-z0-9]([-a-z0-9]{0,61}[a-z0-9])?$")

/** Git 커밋 SHA-1 (소문자 16진수 40자). 저장소가 SHA-256 객체 형식이면 바꿔야 한다 */
private val COMMIT_SHA = Regex("^[0-9a-f]{40}$")

/** 테넌트(팀) ID: RFC 1123 라벨, 42자 이하. 빌드 네임스페이스 telos-build-<id> 차트 제한과 테넌트 파일 스키마에 맞춘다 (ADR 0008, ADR 0032) */
private val TENANT_ID = Regex("^[a-z0-9]([-a-z0-9]{0,40}[a-z0-9])?$")

/** OCI 이미지 index digest (sha256) */
private val IMAGE_DIGEST = Regex("^sha256:[0-9a-f]{64}$")

/** GitHub 소유자·저장소 이름 */
private val REPO_SEGMENT = Regex("^[A-Za-z0-9._-]{1,100}$")

private fun requireMatch(
    kind: String,
    pattern: Regex,
    value: String,
) {
    if (!pattern.matches(value)) throw InvalidIdentifierException("$kind 형식이 아닙니다 (길이 ${value.length})")
}

/** 테넌트(팀) ID */
@JvmInline
value class TenantId(
    val value: String,
) {
    init {
        requireMatch("테넌트 ID", TENANT_ID, value)
    }

    override fun toString(): String = value
}

/** 테넌트 안의 앱 이름 */
@JvmInline
value class AppName(
    val value: String,
) {
    init {
        requireMatch("앱 이름", RFC1123_LABEL, value)
    }

    override fun toString(): String = value
}

/** 배포 환경. 인벤토리의 CLUSTER_ID 다 (design.md §3.3.1, 예: alpha-kr1). TRN 의 환경 자리는 이 값이 아니라 논리 환경이다(ADR 0031, ResourceNames) */
@JvmInline
value class EnvironmentId(
    val value: String,
) {
    init {
        requireMatch("환경 ID", RFC1123_LABEL, value)
    }

    override fun toString(): String = value
}

/** Git 커밋 SHA (소스 커밋, GitOps 커밋, 동기화 리비전) */
@JvmInline
value class CommitSha(
    val value: String,
) {
    init {
        requireMatch("커밋 SHA", COMMIT_SHA, value)
    }

    override fun toString(): String = value
}

/** 이미지 index digest */
@JvmInline
value class ImageDigest(
    val value: String,
) {
    init {
        requireMatch("이미지 digest", IMAGE_DIGEST, value)
    }

    override fun toString(): String = value
}

/** GitHub 저장소 (소유자, 이름). GitOps 저장소 위치를 도구 응답에서 받을 때 쓴다 */
data class GitRepository(
    val owner: String,
    val name: String,
) {
    init {
        requireMatch("저장소 소유자", REPO_SEGMENT, owner)
        requireMatch("저장소 이름", REPO_SEGMENT, name)
        if (name == "." || name == ".." || owner == "." || owner == "..") throw InvalidIdentifierException("저장소 이름 형식이 아닙니다")
    }

    override fun toString(): String = "$owner/$name"

    /** 앱 메타데이터 source.repo 에 쓰는 SSH 주소 (테넌트 저장소 기존 표기와 같다) */
    fun sshUrl(): String = "git@github.com:$owner/$name.git"

    companion object {
        private val SSH = Regex("^git@github\\.com:([^/]+)/([^/]+?)(?:\\.git)?$")
        private val HTTPS = Regex("^https://github\\.com/([^/]+)/([^/]+?)(?:\\.git)?/?$")
        private val SHORT = Regex("^([^/]+)/([^/]+)$")

        /** GitHub 저장소 주소(SSH, HTTPS) 또는 owner/name. 다른 호스트나 형식은 InvalidIdentifierException */
        fun parse(input: String): GitRepository {
            val m =
                listOf(SSH, HTTPS, SHORT).firstNotNullOfOrNull { it.matchEntire(input.trim()) }
                    ?: throw InvalidIdentifierException("저장소 주소 형식이 아닙니다 (GitHub SSH·HTTPS 주소나 owner/name)")
            return GitRepository(m.groupValues[1], m.groupValues[2])
        }
    }
}

/** 배포 기록 목록의 범위: 한 팀의 한 앱의 한 환경 */
data class DeliveryScope(
    val tenant: TenantId,
    val app: AppName,
    val environment: EnvironmentId,
)

/**
 * 배포 기록 하나의 키: 범위 + 소스 커밋 SHA + CI 빌드 번호. 기록은 빌드(이미지) 단위다(같은 커밋 재빌드는 다른 이미지라 따로 배포·롤백된다,
 * 계획 portal-progressive-delivery-fixes FX-D1). 빌드를 보지 못하고 연 기록은 buildNumber 가 null 이고 커밋마다 하나다
 */
data class DeliveryKey(
    val scope: DeliveryScope,
    val commitSha: CommitSha,
    val buildNumber: Long? = null,
)
