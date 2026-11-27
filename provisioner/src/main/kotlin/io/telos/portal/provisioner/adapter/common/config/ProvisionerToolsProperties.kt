package io.telos.portal.provisioner.adapter.common.config

import io.telos.portal.provisioner.application.service.support.ProvisionerSettings.TenantTlsSource
import org.springframework.boot.context.properties.ConfigurationProperties

/**
 * 도구 연결 설정 (5-4 로컬 실행 ADR 0022, 클러스터 안 실행 계획 provisioner-in-cluster).
 * 비밀값은 여기 두지 않는다. 머신 신원으로 OpenBao 에 로그인한 뒤 kv/platform/provisioner/<역할> 에서 읽는다.
 * 신원 경로는 mode 하나로 고른다. 두 경로 설정이 섞이면 기동에서 멈춘다(identityProblems).
 * - local: 래핑 secret_id 파일로 AppRole 로그인, 프로비저너 kubeconfig 파일 (make provision, make portal-dev PROVISIONER=true)
 * - in-cluster: Pod projected 토큰으로 JWT 로그인, Management 는 Pod SA, 대상 클러스터 kubeconfig·빌드 CA 번들은 KV
 * 프로필마다 다른 값(clusters, settings 의 클러스터·도메인·레지스트리)은 application-provisioner-<프로필>.yml 에 둔다(N6 계약).
 * Spring 은 Map 속성을 프로필 사이에서 합치므로 clusters 를 공통 파일에 두면 다른 프로필 클러스터가 섞인다
 */
@ConfigurationProperties("telos.provisioner")
data class ProvisionerToolsProperties(
    val openbaoUrl: String,
    val mode: Mode = Mode.LOCAL,
    val openbaoRoleId: String = "telos-provisioner",
    /** (local) make provisioner-login 이 만든 래핑 secret_id 파일. 읽고 바로 지운다 (1회용) */
    val wrapFile: String = "",
    /** (local) make provisioner-login 이 만든 프로비저너 kubeconfig */
    val kubeconfig: String = "",
    /** (in-cluster) OpenBao JWT 로그인 */
    val openbaoJwt: OpenBaoJwt = OpenBaoJwt(),
    /** (in-cluster) 대상 클러스터 kubeconfig KV 경로 접두. <접두>/<CLUSTER_ID> 의 필드 kubeconfig (PI-D3) */
    val clusterKubeconfigKv: String = "",
    /** (in-cluster) 빌드 Pod CA 번들 KV 경로. 필드 pem (Ansible 이 로컬 build-ca-bundle.pem 과 같은 본문으로 넣는다) */
    val caBundleKv: String = "",
    val harborUrl: String,
    val keycloakUrl: String,
    val keycloakRealm: String = "telos",
    val githubApiUrl: String = "https://api.github.com",
    /** CLUSTER_ID → 컨텍스트 이름 (인벤토리와 같게). in-cluster 는 대상 클러스터 KV kubeconfig 의 컨텍스트 이름이다 */
    val clusters: Map<String, String>,
    /** 테넌트 목록 원본 저장소 (telos-gitops) */
    val platformRepo: String = "",
    val settings: Settings = Settings(),
    val lease: Lease = Lease(),
    val callerAuth: CallerAuth = CallerAuth(),
) {
    enum class Mode { LOCAL, IN_CLUSTER }

    data class OpenBaoJwt(
        /** auth 마운트 (jwt-telos-<Management CLUSTER_ID>) */
        val mount: String = "",
        val role: String = "",
        /** projected SA 토큰 파일 (audience openbao) */
        val tokenFile: String = "",
    ) {
        val empty: Boolean
            get() = mount.isBlank() && role.isBlank() && tokenFile.isBlank()
    }

    /** 적용 잠금 Lease (Management, 이름·네임스페이스는 계약 고정값). 로컬은 TELOS_PROVISIONER_LEASE 로 켠다(A1 전 기본 false) */
    data class Lease(
        val enabled: Boolean = false,
        /** pod:<Pod 이름> 또는 local:<사용자> */
        val holder: String = "",
    )

    /** 내부 API(/internal/provisioner) 호출자 확인: TokenReview(audience) 뒤 주체가 허용 목록에 있을 때만 (PI-D4) */
    data class CallerAuth(
        val enabled: Boolean = false,
        val audience: String = "telos-provisioner",
        val allowedSubjects: List<String> = emptyList(),
    )

    /** 대조 설정 (ProvisionerSettings 로 바뀐다). 비밀값이 아니다 */
    data class Settings(
        val profile: String = "",
        val managementCluster: String = "",
        val targetClusters: List<String> = emptyList(),
        val deployEnvCluster: String = "",
        val registryHost: String = "",
        /** (local) 빌드 Pod CA 번들 파일. in-cluster 는 caBundleKv 를 쓴다 */
        val caCertFile: String = "",
        val knownHosts: String = "",
        val branchProtectionRequired: Boolean = true,
        val domain: String = "telos.internal",
        /** 테넌트 이미지 서명·SBOM 검증 동작 (Deny|Audit, design.md §3.8) */
        val imageVerifyAction: String = "Deny",
        val sbomVerifyAction: String = "Deny",
        /** 대상 클러스터 테넌트 인증서 출처 issuer|external (N6 계약 D2) */
        val tenantTlsSource: TenantTlsSource = TenantTlsSource.ISSUER,
    )

    /**
     * 신원 설정 검사. 빈 목록이면 맞다. 두 경로 값이 섞이면(예: in-cluster 에 래핑 파일) 사유를 돌려준다.
     * 클러스터 안 실행은 내부 API 를 0.0.0.0 에 열므로 호출자 확인과 Lease 를 반드시 켠다
     */
    fun identityProblems(): List<String> =
        buildList {
            if (lease.enabled && !HOLDER.matches(lease.holder)) add("lease.holder 는 pod:<이름> 또는 local:<사용자> 형식이다")
            when (mode) {
                Mode.LOCAL -> {
                    if (wrapFile.isBlank()) add("local 은 wrap-file 이 필요하다 (make provisioner-login)")
                    if (kubeconfig.isBlank()) add("local 은 kubeconfig 가 필요하다 (make provisioner-login)")
                    if (settings.caCertFile.isBlank()) add("local 은 settings.ca-cert-file 이 필요하다")
                    if (!openbaoJwt.empty) add("local 에 클러스터 안 값 openbao-jwt 가 섞였다")
                    if (clusterKubeconfigKv.isNotBlank()) add("local 에 클러스터 안 값 cluster-kubeconfig-kv 가 섞였다")
                    if (caBundleKv.isNotBlank()) add("local 에 클러스터 안 값 ca-bundle-kv 가 섞였다")
                }
                Mode.IN_CLUSTER -> {
                    if (wrapFile.isNotBlank()) add("in-cluster 에 로컬 값 wrap-file 이 섞였다")
                    if (kubeconfig.isNotBlank()) add("in-cluster 에 로컬 값 kubeconfig 가 섞였다")
                    if (settings.caCertFile.isNotBlank()) add("in-cluster 에 로컬 값 settings.ca-cert-file 이 섞였다")
                    if (openbaoJwt.mount.isBlank() || openbaoJwt.role.isBlank() || openbaoJwt.tokenFile.isBlank()) {
                        add("in-cluster 는 openbao-jwt.mount·role·token-file 이 필요하다")
                    }
                    if (clusterKubeconfigKv.isBlank()) add("in-cluster 는 cluster-kubeconfig-kv 가 필요하다")
                    if (caBundleKv.isBlank()) add("in-cluster 는 ca-bundle-kv 가 필요하다")
                    if (!lease.enabled) add("in-cluster 는 lease.enabled 가 true 여야 한다")
                    if (!callerAuth.enabled || callerAuth.allowedSubjects.isEmpty()) {
                        add("in-cluster 는 caller-auth(enabled, allowed-subjects)가 필요하다 (내부 API 를 0.0.0.0 에 연다)")
                    }
                }
            }
        }

    private companion object {
        val HOLDER = Regex("^(pod|local):[A-Za-z0-9][A-Za-z0-9._@-]{0,62}$")
    }
}
