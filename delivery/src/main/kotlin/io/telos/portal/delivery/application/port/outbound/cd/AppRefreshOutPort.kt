package io.telos.portal.delivery.application.port.outbound.cd

import io.telos.portal.delivery.domain.model.DeliveryScope

/**
 * GitOps 도구에 한 환경 앱을 다시 비교하게 한다 (gitops-cd 역할, 포털 조회 계정 telos-portal-cd-read).
 * 포털이 전략 파일을 기본 브랜치에 바로 커밋한 뒤 부른다. 오래된 매니페스트·diff 캐시로 동기화가 새 객체만 적용하고
 * HTTPRoute 를 건너뛰어 Rollout 이 멈춘 일을 막는다 (ADR 0035, 2026-11-30 nhncloud alpha 실측)
 */
interface AppRefreshOutPort {
    /**
     * 범위(팀·앱·환경)의 Application 을 hard refresh 한다(매니페스트 캐시를 버린다). 요청했으면 true,
     * Application 이 없거나 권한 밖이면 false. 도구 호출이 실패하면 ToolApiException
     */
    fun hardRefresh(scope: DeliveryScope): Boolean
}
