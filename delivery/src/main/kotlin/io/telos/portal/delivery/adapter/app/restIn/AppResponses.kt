package io.telos.portal.delivery.adapter.app.restIn

import io.telos.portal.delivery.application.port.inbound.app.AppSummaryResult

/** 앱 목록 항목 (CLAUDE.md §5-1). environments 는 사용자가 읽을 수 있는 환경만, 이름 오름차순이다 */
data class AppResponse(
    val tenant: String,
    val app: String,
    val environments: List<AppEnvironmentResponse>,
) {
    companion object {
        fun from(r: AppSummaryResult) =
            AppResponse(
                tenant = r.key.tenant.value,
                app = r.key.app.value,
                environments =
                    r.environments.map {
                        AppEnvironmentResponse(
                            it.environment.value,
                            it.sync.name,
                            it.health.name,
                            it.deployEnv,
                        )
                    },
            )
    }
}

data class AppEnvironmentResponse(
    val environment: String,
    /** SYNCED, OUT_OF_SYNC, UNKNOWN */
    val syncStatus: String,
    /** HEALTHY, PROGRESSING, DEGRADED, SUSPENDED, MISSING, UNKNOWN */
    val healthStatus: String,
    /** 테넌트의 CI 배포 환경(DEPLOY_ENV)이면 true. 롤백이 즉시 커밋이고, 아니면 PR 이다 (화면 버튼 문구). app.yaml autoDeploy 와는 다른 값이다 */
    val deployEnv: Boolean,
)
