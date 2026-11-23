package io.telos.portal.provisioner.adapter.common.config

import org.springframework.boot.context.properties.ConfigurationProperties

/**
 * 도구 연결 설정 (5-4 로컬 실행, ADR 0022). 주소는 port-forward 로 받은 로컬 주소다.
 * 비밀값은 여기 두지 않는다. AppRole 로그인 뒤 OpenBao kv/platform/provisioner/<역할> 에서 읽는다.
 */
@ConfigurationProperties("telos.provisioner")
data class ProvisionerToolsProperties(
    val openbaoUrl: String,
    val openbaoRoleId: String = "telos-provisioner",
    /** make provisioner-login 이 만든 래핑 secret_id 파일. 읽고 바로 지운다 (1회용) */
    val wrapFile: String,
    val harborUrl: String,
    val keycloakUrl: String,
    val keycloakRealm: String = "telos",
    val githubApiUrl: String = "https://api.github.com",
    /** make provisioner-login 이 만든 프로비저너 kubeconfig */
    val kubeconfig: String,
    /** CLUSTER_ID → 컨텍스트 이름 (인벤토리와 같게) */
    val clusters: Map<String, String>,
    /** 테넌트 목록 원본 저장소 (telos-gitops) */
    val platformRepo: String = "",
    val settings: Settings = Settings(),
) {
    /** 대조 설정 (ProvisionerSettings 로 바뀐다). 비밀값이 아니다 */
    data class Settings(
        val profile: String = "",
        val managementCluster: String = "",
        val targetClusters: List<String> = emptyList(),
        val deployEnvCluster: String = "",
        val registryHost: String = "",
        val caCertFile: String = "",
        val knownHosts: String = "",
        val branchProtectionRequired: Boolean = true,
        val domain: String = "telos.internal",
        /** 테넌트 이미지 서명·SBOM 검증 동작 (Deny|Audit, design.md §3.8) */
        val imageVerifyAction: String = "Deny",
        val sbomVerifyAction: String = "Deny",
    )
}
