package io.telos.portal.delivery.application.port.inbound.refresh

/** 도구 이벤트. 값은 외부 입력이라 문자열로 받아 유스케이스가 검사한다 */
sealed class DeliveryEvent {
    /** Jenkins 빌드 이벤트. Job 경로는 <tenant>/<app>/<branch> 다 (env.JOB_NAME) */
    data class CiJob(
        val jobPath: String,
    ) : DeliveryEvent()

    /** Argo CD notifications 이벤트. Application 이름 */
    data class GitOpsApplication(
        val name: String,
    ) : DeliveryEvent()
}

enum class RefreshOutcome { REFRESHED, COALESCED, IGNORED }
