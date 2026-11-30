package io.telos.portal.delivery.application.port.inbound.strategy

import io.telos.portal.delivery.domain.model.AppName
import io.telos.portal.delivery.domain.model.EnvironmentId
import io.telos.portal.delivery.domain.model.TenantId

/**
 * 배포 전략 변경 (계획서 핵심 로직 1, PD-D3). 테넌트 GitOps 저장소의 앱 공통 파일 apps/<app>/values-strategy.yaml 을 통째로 쓴다.
 * 클러스터에는 쓰지 않는다. 인가는 부르는 쪽이 먼저 한다(app:Configure, 자동 배포 환경의 앱 리소스)
 */
interface ChangeDeliveryStrategyInPort {
    /**
     * 인가에 쓸 환경: 그 앱의 CI 자동 배포 환경(DeployEnvPolicy). 앱이 GitOps 도구에 없으면 설정 기본값(ci-environment)을 준다
     * (없는 앱도 다른 팀이면 404 NOT_FOUND 로 끝나게 인가를 먼저 한다). 도구 호출 실패는 ToolApiFailedException(502)
     */
    fun configureEnvironment(
        tenant: TenantId,
        app: AppName,
    ): EnvironmentId

    /**
     * 앱이 없으면 AppNotFoundException(404), 워크로드가 점진 전략을 지원하지 않으면 StrategyNotSupportedException(422),
     * 어느 환경이든 Rollout 이 진행 중이면 RolloutInProgressException(409), 도구 호출 실패는 ToolApiFailedException(502)
     */
    fun change(command: ChangeStrategyCommand): StrategyChangeResult
}
