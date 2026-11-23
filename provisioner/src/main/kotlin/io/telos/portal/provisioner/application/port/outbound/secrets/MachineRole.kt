package io.telos.portal.provisioner.application.port.outbound.secrets

/** 클러스터 SA 에 묶는 머신 인증 역할 (OpenBao JWT 역할). 비교하는 필드만 둔다 */
data class MachineRole(
    val boundSubject: String,
    val boundAudiences: List<String>,
    val policies: List<String>,
    val tokenTtlSeconds: Long,
)
