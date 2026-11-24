package io.telos.portal.delivery.adapter.connect.restIn

/**
 * 저장소 연결 요청. sourceRepository 는 GitHub SSH·HTTPS 주소나 owner/name.
 * environments 를 비우면 팀의 첫 환경, workloadType 은 SERVICE(기본)·WORKER, containerPort 기본 8080, autoDeploy 기본 true
 */
data class ConnectRequest(
    val app: String,
    val sourceRepository: String,
    val environments: List<String> = emptyList(),
    val workloadType: String? = null,
    val containerPort: Int? = null,
    val autoDeploy: Boolean? = null,
)
