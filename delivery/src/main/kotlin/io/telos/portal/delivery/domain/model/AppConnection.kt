package io.telos.portal.delivery.domain.model

import io.telos.portal.delivery.domain.exception.ConnectRequestInvalidException

/** 표준 앱 차트(telos-app)의 워크로드 종류 중 저장소 연결로 고를 수 있는 것. cronjob 은 일정 값이 필요해 사람이 values 에서 고친다 */
enum class WorkloadType(
    val chartValue: String,
) {
    SERVICE("service"),
    WORKER("worker"),
    ;

    companion object {
        /** API 값(UPPER_SNAKE_CASE). 비우면 SERVICE. 그 밖은 ConnectRequestInvalidException */
        fun parse(value: String?): WorkloadType =
            if (value == null) {
                SERVICE
            } else {
                entries.firstOrNull { it.name == value }
                    ?: throw ConnectRequestInvalidException("워크로드 종류는 ${entries.joinToString { it.name }} 중 하나입니다")
            }
    }
}

/**
 * 저장소 연결로 테넌트 GitOps 저장소에 만들 앱 정의 (design.md §3.11 저장소 연결, 테넌트 저장소 apps/<app>/).
 * 이름 길이는 표준 앱 차트 검증(앱 40자)과 앱 네임스페이스 app-<tenant>-<app> 63자 상한을 함께 지킨다.
 * environments 의 첫 항목이 CI 자동 배포 대상이다(app.yaml 규칙)
 */
data class AppConnectionSpec(
    val tenant: TenantId,
    val app: AppName,
    val source: GitRepository,
    val environments: List<EnvironmentId>,
    val workload: WorkloadType,
    val containerPort: Int,
    val autoDeploy: Boolean,
) {
    init {
        if (app.value.length > MAX_APP) throw ConnectRequestInvalidException("앱 이름은 ${MAX_APP}자 이하입니다")
        if (NAMESPACE_PREFIX.length + tenant.value.length + 1 + app.value.length > MAX_LABEL) {
            throw ConnectRequestInvalidException("팀 ID 와 앱 이름을 합친 앱 네임스페이스 이름이 ${MAX_LABEL}자를 넘습니다")
        }
        if (environments.isEmpty()) throw ConnectRequestInvalidException("배포 환경을 하나 이상 고르세요")
        if (environments.toSet().size != environments.size) throw ConnectRequestInvalidException("배포 환경이 겹칩니다")
        if (containerPort !in MIN_PORT..MAX_PORT) throw ConnectRequestInvalidException("컨테이너 포트는 $MIN_PORT~$MAX_PORT 입니다 (비루트 실행)")
    }

    private companion object {
        const val MAX_APP = 40
        const val MAX_LABEL = 63
        const val NAMESPACE_PREFIX = "app-"
        const val MIN_PORT = 1024
        const val MAX_PORT = 65535
    }
}
