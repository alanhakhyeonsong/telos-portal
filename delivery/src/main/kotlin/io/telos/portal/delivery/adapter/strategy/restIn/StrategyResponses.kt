package io.telos.portal.delivery.adapter.strategy.restIn

import io.telos.portal.delivery.application.port.inbound.strategy.StrategyChangeResult

/** 배포 전략 변경 접수. 반영은 Argo CD 동기화가 하고, 진행은 Location 의 Rollout 상태로 본다 */
data class StrategyChangeResponse(
    /** 요청한 전략 ROLLING, BLUE_GREEN, CANARY */
    val strategy: String,
    /** 점진 → 롤링 두 단계 중 1단계(detach)를 썼다. 2단계는 포털 주기 조회가 이어 쓴다 */
    val twoStep: Boolean,
    /** COMMIT(자동 배포 환경만: 기본 브랜치에 바로 커밋), PULL_REQUEST(그 밖), UNCHANGED(이미 같은 값) */
    val mode: String,
    val gitopsCommit: String?,
    val pullRequestUrl: String?,
    /** 블루그린 쿼터 경고, 롤링 전환 전 정리 확인 못함 경고. 진행은 막지 않는다(PD-D7). 없으면 빈 배열 */
    val warnings: List<QuotaWarningResponse>,
) {
    companion object {
        fun from(r: StrategyChangeResult) =
            StrategyChangeResponse(
                r.strategy.name,
                r.twoStep,
                r.mode.name,
                r.gitopsCommit?.value,
                r.pullRequestUrl,
                r.warnings.map {
                    QuotaWarningResponse(
                        it.environment.value,
                        it.kind.name,
                        it.resource,
                        it.required,
                        it.available,
                        it.reason,
                    )
                },
            )
    }
}

/** 환경 하나의 쿼터 경고. INSUFFICIENT 는 자원·필요량·여유, UNVERIFIED 는 사유가 있다 */
data class QuotaWarningResponse(
    val environment: String,
    /** INSUFFICIENT(여유 부족), UNVERIFIED(확인 못함), SCALE_DOWN_UNVERIFIED(롤링 전환 전 이전 버전 정리 여부를 확인 못함) */
    val kind: String,
    /** 쿼터 자원 키 (requests.cpu, requests.memory, pods 등) */
    val resource: String?,
    /** 전환 동안 더 필요한 양 (예: 500m, 512Mi, 2) */
    val required: String?,
    /** 지금 여유 (hard - used) */
    val available: String?,
    val reason: String?,
)
