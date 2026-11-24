package io.telos.portal.delivery.adapter.event.restIn

/** Jenkins 빌드 이벤트 (표준 파이프라인이 보낸다). job 은 env.JOB_NAME */
data class CiEngineEventRequest(
    val job: String,
)

/** Argo CD notifications 이벤트. application 은 Application 이름 */
data class GitOpsCdEventRequest(
    val application: String,
)
