package io.telos.portal.provisioner.application.service.components

import io.telos.portal.provisioner.application.port.outbound.MemberRole

/**
 * 플랫폼이 정하는 대조 설정 (테넌트가 고치는 파일에 두지 않는다). 값은 5-4 전 임시 역할과 같다 (맥락노트 P5 명세).
 * caCertificate 는 끝 줄바꿈 없이, knownHosts 는 끝 줄바꿈 포함으로 준다 (기존 ConfigMap 과 같게).
 */
data class ProvisionerSettings(
    /** deploy key 제목 telos-<profile>-... */
    val profile: String,
    val managementCluster: String,
    /** 대상 클러스터 CLUSTER_ID (D3 정책·역할을 클러스터마다 만든다) */
    val targetClusters: List<String>,
    /** telos-build-sources 의 DEPLOY_ENV */
    val deployEnvCluster: String,
    val registryHost: String,
    val caCertificate: String,
    val knownHosts: String,
    val branchProtectionRequired: Boolean,
    val gitopsBranch: String = "main",
    val immutableTagPattern: String = "*-*-*",
    val robotDurationDays: Int = 90,
    val robotRotateBeforeDays: Long = 14,
    val operatorMembers: Map<String, MemberRole> =
        mapOf("telos-viewers" to MemberRole.LIMITED_GUEST, "telos-operators" to MemberRole.GUEST),
    val appQuota: Map<String, String> = mapOf("pods" to "10", "requests.cpu" to "2", "requests.memory" to "2Gi", "limits.memory" to "4Gi"),
    val esoSubject: String = "system:serviceaccount:telos-external-secrets:external-secrets",
    val esoAudience: String = "openbao",
    val esoTokenTtlSeconds: Long = 600,
    val esRefreshInterval: String = "1h",
)
