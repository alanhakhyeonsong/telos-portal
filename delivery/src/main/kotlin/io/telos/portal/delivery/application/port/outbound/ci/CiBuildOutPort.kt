package io.telos.portal.delivery.application.port.outbound.ci

import io.telos.portal.delivery.domain.model.AppName
import io.telos.portal.delivery.domain.model.TenantId

/** CI 엔진(ci-engine 역할)의 빌드 조회. 포털 조회 계정으로 읽는다 (design.md §3.11.4) */
interface CiBuildOutPort {
    /**
     * 앱의 배포 브랜치 빌드를 최신 것부터 최대 limit 개. Job 이 없으면 빈 목록.
     * 소스 커밋을 알 수 없거나 값 형식이 틀린 빌드는 빼고 준다. 도구 호출이 실패하면 ToolApiException
     */
    fun recentBuilds(
        tenant: TenantId,
        app: AppName,
        limit: Int,
    ): List<CiBuild>

    /** 앱의 배포 브랜치 Job 이 있으면 true (프로비저너 앱 대조가 만든다). 도구 호출이 실패하면 ToolApiException */
    fun jobExists(
        tenant: TenantId,
        app: AppName,
    ): Boolean
}
