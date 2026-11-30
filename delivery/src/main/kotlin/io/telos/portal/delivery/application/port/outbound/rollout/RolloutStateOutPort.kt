package io.telos.portal.delivery.application.port.outbound.rollout

import io.telos.portal.delivery.domain.model.DeliveryScope

/**
 * 점진 배포 상태 조회 (gitops-cd 역할, 포털 조회 계정 telos-portal-cd-read). Argo CD 리소스 API 로 Application 이 관리하는
 * Rollout·HTTPRoute·Service live 객체를 읽는다(2026-11-30 실측: 조회 계정 applications get 으로 200, ADR 0035)
 */
interface RolloutStateOutPort {
    /**
     * 범위(팀·앱·환경)의 Rollout 관찰. Application 이 없으면 null, Application 은 있는데 Rollout 이 없으면 target null·전략 ROLLING.
     * 도구 호출이 실패하면 ToolApiException
     */
    fun rollout(scope: DeliveryScope): ObservedRollout?

    /**
     * 앱 Service(이름 = 앱 이름) selector 에 Rollouts 해시 라벨(rollouts-pod-template-hash)이 있으면 true, 없으면 false.
     * Application 이나 Service 가 없으면 null. 점진 → 롤링 2단계로 가도 되는지 본다(ADR 0035 실측 8·9). 도구 호출이 실패하면 ToolApiException
     */
    fun serviceSelectorHashed(scope: DeliveryScope): Boolean?
}
