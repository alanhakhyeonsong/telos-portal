package io.telos.portal.delivery.adapter.common.config

import org.springframework.boot.context.properties.ConfigurationProperties

/**
 * 배포 기록 주기 조회의 도구 연결 (5-5 P4). 주소는 로컬 개발에서 port-forward 로 받은 주소다.
 * 자격 증명은 포털 조회 계정이고 OpenBao kv/platform/portal/<역할> 에 있다. 로컬 개발은 make portal-dev 가 configtree 파일(0600)로 준다.
 * 설정 파일과 환경 변수에는 넣지 않는다
 */
@ConfigurationProperties("telos.portal.delivery")
data class DeliveryToolsProperties(
    val jenkinsUrl: String,
    val argocdUrl: String,
    val harborUrl: String,
    val keycloakUrl: String,
    val keycloakRealm: String = "telos",
    val githubApiUrl: String = "https://api.github.com",
    /** CI 가 자동 배포하는 환경 (design.md §4.4, 로컬 프로필 alpha) */
    val ciEnvironment: String = "alpha",
    /** 배포 브랜치. Jenkins 멀티브랜치 Job 경로 <tenant>/<app>/<branch> 의 마지막 자리다 */
    val ciBranch: String = "main",
    /** 빌드의 Git 체크아웃 중 앱 소스가 아닌 것(공유 파이프라인 라이브러리)의 원격 주소 */
    val ciLibraryRemotes: List<String> = emptyList(),
    /** 저장소 연결로 만드는 새 앱의 표준 앱 차트 버전 (정확한 값, 차트를 올리면 같이 올린다) */
    val appChartVersion: String = DEFAULT_APP_CHART_VERSION,
    val poll: Poll = Poll(),
    val ciEngine: ClientCredentials = ClientCredentials(),
    /** 빌드 실행·중단 전용 계정 (ADR 0017) */
    val ciEngineRun: ClientCredentials = ClientCredentials(),
    val gitopsCd: ClientCredentials = ClientCredentials(),
    /**
     * Argo CD Rollout 액션 전용 계정 telos-portal-cd-action (PD-D9, ADR 0035). 조회 계정에 쓰기를 섞지 않는다.
     * 비어 있으면 기동은 하고 Rollout 액션 API 만 503 TOOLS_DISABLED 다. 값은 /secrets 파일(KV platform/portal/gitops-cd/action)
     */
    val gitopsCdAction: ClientCredentials = ClientCredentials(),
    val sourceControl: AppCredentials = AppCredentials(),
    val containerRegistry: RobotCredentials = RobotCredentials(),
) {
    /** 레지스트리 robot. 비밀값이라 data class 로 만들지 않는다 */
    class RobotCredentials(
        val username: String = "",
        val password: String = "",
    ) {
        override fun toString(): String = "RobotCredentials(username=$username, password=<REDACTED>)"
    }

    data class Poll(
        val enabled: Boolean = false,
        val buildWindow: Int = DEFAULT_BUILD_WINDOW,
    )

    /** Keycloak 서비스 계정 (client_credentials). 비밀값이라 data class 로 만들지 않는다 */
    class ClientCredentials(
        val clientId: String = "",
        val clientSecret: String = "",
    ) {
        override fun toString(): String = "ClientCredentials(clientId=$clientId, secret=<REDACTED>)"
    }

    /** GitHub App. 비밀값이라 data class 로 만들지 않는다 */
    class AppCredentials(
        val appId: String = "",
        val privateKey: String = "",
    ) {
        override fun toString(): String = "AppCredentials(appId=$appId, key=<REDACTED>)"
    }

    private companion object {
        const val DEFAULT_BUILD_WINDOW = 10
        const val DEFAULT_APP_CHART_VERSION = "0.1.0"
    }
}
