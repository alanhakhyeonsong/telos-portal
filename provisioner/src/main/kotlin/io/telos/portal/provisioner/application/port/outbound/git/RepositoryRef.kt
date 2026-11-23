package io.telos.portal.provisioner.application.port.outbound.git

/** 저장소 주소(SSH 또는 HTTPS)와 브랜치 */
data class RepositoryRef(
    val url: String,
    val branch: String = "main",
)
