package io.telos.portal.provisioner.application.service.support

import io.telos.portal.provisioner.application.port.outbound.registry.MemberRole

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
    /** 프로필 도메인 (OpenBao 진입 openbao.ops.<domain>, 앱 apps.<domain>) */
    val domain: String = "telos.internal",
    /** 대상 클러스터 테넌트 이미지 검증 동작 (target_platform_addons 와 같은 값, Deny|Audit) */
    val imageVerifyAction: String = "Deny",
    val sbomVerifyAction: String = "Deny",
    /** 대상 클러스터 사용자 앱 Gateway (design.md §6.1.1) */
    val gatewayNamespace: String = "telos-gateway",
    val gatewayName: String = "public",
    val gatewayClassName: String = "telos",
    val gatewayPort: Int = 443,
    /** CI 엔진(Jenkins) 네임스페이스와 JCasC 조각 라벨 (차트 config-reload sidecar 가 읽는다) */
    val ciNamespace: String = "telos-jenkins",
    val ciConfigLabel: String = "jenkins-jenkins-config",
    /**
     * 포털 런타임 조회 (5-5, design.md §3.13.6). 대상 클러스터의 SA·조회 ClusterRole 은 Ansible 이 만들고,
     * 프로비저너는 앱 네임스페이스마다 같은 이름 RoleBinding 으로 묶는다(VAP 가 이 모양만 허용한다)
     */
    val portalNamespace: String = "telos-portal",
    val portalRuntimeRole: String = "telos-portal-runtime-read",
    val portalRuntimeServiceAccount: String = "telos-portal-runtime",
) {
    val appsDomain: String get() = "apps.$domain"
    val openbaoServer: String get() = "https://openbao.ops.$domain"
}
