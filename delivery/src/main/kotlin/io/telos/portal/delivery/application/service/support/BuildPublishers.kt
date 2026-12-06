package io.telos.portal.delivery.application.service.support

import io.telos.portal.delivery.domain.exception.InvalidIdentifierException
import io.telos.portal.delivery.domain.model.AppName
import io.telos.portal.delivery.domain.model.TenantId

/**
 * 이미지를 게시한 앱 찾기. 같은 팀의 다른 앱 빌드가 이미지를 함께 게시할 수 있다(파이프라인 alsoPublish, 계획 provisioner-in-cluster PI-D7.
 * 예: platform/portal-api 빌드가 portal-provisioner 에도 같은 digest 를 쓴다). 그런 앱은 자기 CI Job 이 없어서 빌드 관찰이 게시한 앱의 Job 을 봐야 한다.
 * 원본은 값 파일 trace.buildId 다. Jenkins BUILD_TAG 라 jenkins-<팀>-<앱>-<배포 브랜치>-<번호> 이다(Job 경로의 / 가 - 로 바뀐다).
 * 팀과 브랜치를 알고 있어 가운데가 앱 이름으로 정해진다. 팀 ID 접두 충돌은 등록 규칙이 막는다(ADR 0008)
 */
object BuildPublishers {
    private const val PREFIX = "jenkins-"

    /** trace.buildId 를 쓴 빌드의 앱. 형식이 다르거나(손으로 고친 값 파일, 다른 CI) 앱 이름이 아니면 null */
    fun publisher(
        tenant: TenantId,
        branch: String,
        buildId: String?,
    ): AppName? {
        val id = buildId ?: return null
        val head = "$PREFIX${tenant.value}-"
        val tail = Regex("-${Regex.escape(branch)}-[0-9]+$").find(id) ?: return null
        if (!id.startsWith(head) || tail.range.first <= head.length) return null
        return try {
            AppName(id.substring(head.length, tail.range.first))
        } catch (_: InvalidIdentifierException) {
            null
        }
    }

    /** trace.buildId 의 빌드 번호(BUILD_TAG 끝 숫자). 게시한 앱을 알 수 없는 형식이면 null (publisher 와 같은 규칙) */
    fun buildNumber(
        tenant: TenantId,
        branch: String,
        buildId: String?,
    ): Long? {
        publisher(tenant, branch, buildId) ?: return null
        return buildId?.substringAfterLast('-')?.toLongOrNull()
    }
}
