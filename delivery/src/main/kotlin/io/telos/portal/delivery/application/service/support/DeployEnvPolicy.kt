package io.telos.portal.delivery.application.service.support

import io.telos.portal.delivery.DeliveryPollEnabled
import io.telos.portal.delivery.application.port.outbound.cd.AppSyncState
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component

/**
 * 테넌트별 CI 배포 환경 판정 (design.md §3.11.3, 계획 portal-observe-mgmt-delivery A1). CI 게시 단계가 values-image.yaml 을 커밋하는 환경이다.
 * 원본은 테넌트 카탈로그 deploy.targetClusters 의 이 프로필 첫 항목이고(프로비저너가 빌드 네임스페이스에 넣는 DEPLOY_ENV 와 같은 규칙),
 * 테넌트 ApplicationSet 이 그 환경의 Application 에 라벨 telos.io/deploy-env=true 를 단다. 포털은 카탈로그를 직접 읽지 않는다.
 * 앱 app.yaml 의 autoDeploy(CI 가 커밋할지 여부)와는 다른 값이다. autoDeploy=false 앱도 롤백은 이 환경에서 즉시 커밋이다.
 * 라벨이 없으면(라벨 도입 전 Application) 설정 기본값 telos.portal.delivery.ci-environment 와 같은 환경이다.
 * 주기 조회(빌드 관찰), 웹훅 대상 재계산, 롤백 분기(즉시 커밋 또는 PR), 앱 목록 표시가 이 판정 하나를 쓴다
 */
@Component
@DeliveryPollEnabled
class DeployEnvPolicy(
    private val settings: PollSettings,
) {
    fun deployEnv(state: AppSyncState): Boolean {
        state.deployEnv?.let { return it }
        // 라벨이 없거나 true·false 가 아니다. 테넌트 차트 0.4.0 반영 전이거나 라벨 오타다
        log.debug("deploy-env 라벨 없음, 기본값으로 판정 scope={} default={}", state.scope, settings.ciEnvironment)
        return state.scope.environment == settings.ciEnvironment
    }

    /** 팀·앱의 환경들 중 CI 배포 환경. 없으면 null. 둘 이상이면(카탈로그 규칙상 생기지 않는다) 경고하고 첫 것을 쓴다 */
    fun pick(states: List<AppSyncState>): AppSyncState? {
        val matched = states.filter(::deployEnv)
        if (matched.size > 1) log.warn("CI 배포 환경이 둘 이상이다 scopes={}", matched.map { it.scope })
        return matched.firstOrNull()
    }

    private companion object {
        val log = LoggerFactory.getLogger(DeployEnvPolicy::class.java)
    }
}
