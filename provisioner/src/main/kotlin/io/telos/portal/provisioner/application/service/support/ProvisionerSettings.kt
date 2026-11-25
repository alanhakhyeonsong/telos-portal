package io.telos.portal.provisioner.application.service.support

import io.telos.portal.provisioner.application.port.outbound.registry.MemberRole
import io.telos.portal.provisioner.domain.exception.CatalogInvalidException
import io.telos.portal.provisioner.domain.model.AppSpec
import io.telos.portal.provisioner.domain.model.TenantSpec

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
    /** 대상 클러스터 테넌트 와일드카드 인증서를 어디서 얻는가 (N6 계약 D2). local 은 ISSUER, nhncloud 는 EXTERNAL */
    val tenantTlsSource: TenantTlsSource = TenantTlsSource.ISSUER,
    /**
     * 운영자 팀 소속 원하는 상태: Keycloak 사용자 ID → 테넌트 ID 목록 (2026-11-25 결정).
     * 원본은 telos-platform profiles/<프로필>/operators.yaml 의 teams 이고, Ansible 이 사용자 ID 로 바꿔 KV platform/provisioner/operator-teams 에 둔다
     */
    val operatorTeams: Map<String, List<String>> = emptyMap(),
) {
    /** 이 테넌트 팀 그룹에 넣을 운영자 사용자 ID */
    fun operatorsOf(tenant: TenantSpec): List<String> = operatorTeams.filterValues { tenant.id.value in it }.keys.sorted()

    val appsDomain: String get() = "apps.$domain"
    val openbaoServer: String get() = "https://openbao.ops.$domain"

    /** 이 프로필이 아는 클러스터 (대상 클러스터와 Management). 다른 프로필 id 는 모른다 (N6 계약 D1) */
    val knownClusters: List<String> get() = targetClusters + managementCluster

    /**
     * 테넌트 배포 대상 클러스터 (5-5 P7, D4). 테넌트 파일 값이 없으면 프로필 값이다.
     * 테넌트 파일에는 두 프로필 id 를 함께 적으므로(예: [alpha, alpha-kr1]) 이 프로필이 아는 클러스터만 남기고 나머지는 무시한다(N6 계약 D1).
     * 거른 결과가 비었거나, 중복이 있거나, Management 를 플랫폼 테넌트가 아닌 테넌트가 쓰면(사용자 앱이 Management 에서 돌지 않게)
     * 원본 데이터 오류 CatalogInvalidException 이다
     */
    fun targetsOf(tenant: TenantSpec): List<String> {
        val declared = tenant.targetClusters ?: return targetClusters
        val known = declared.filter { it in knownClusters }
        val invalid =
            when {
                declared.isEmpty() -> "비어 있다"
                known.isEmpty() -> unknownMessage(declared)
                known.distinct().size != known.size -> "같은 클러스터가 두 번 있다"
                managementCluster in known && tenant.id.value != PLATFORM_TENANT -> "$managementCluster 는 플랫폼 테넌트만 쓸 수 있다"
                else -> null
            }
        if (invalid != null) throw CatalogInvalidException("tenants/${tenant.id}.yaml deploy.targetClusters: $invalid")
        return known
    }

    /**
     * 앱 네임스페이스를 만들 대상 클러스터. app.yaml environments[].clusterId 중 이 프로필이 아는 것만 남기고(N6 계약 D1)
     * Management 는 뺀다(포털 네임스페이스는 telos-gitops 가 만든다, 5-5 P7). 선언이 있는데 아는 것이 하나도 없으면 CatalogInvalidException 이다
     */
    fun appNamespaceTargetsOf(app: AppSpec): List<String> {
        val known = app.clusters.filter { it in knownClusters }
        if (app.clusters.isNotEmpty() && known.isEmpty()) {
            throw CatalogInvalidException("apps/${app.name}/app.yaml environments[].clusterId: ${unknownMessage(app.clusters)}")
        }
        return known.distinct().filter { it != managementCluster }
    }

    private fun unknownMessage(declared: List<String>) =
        "이 프로필($profile)이 아는 클러스터가 없다 (선언 ${declared.joinToString()}, 아는 클러스터 ${knownClusters.joinToString()})"

    /**
     * 테넌트 오브젝트(ClusterSecretStore openbao-<t>, ESO 머신 역할 eso-<t>, 검증 정책, Gateway 리스너)를 만들 대상 클러스터.
     * Management 는 뺀다: 플랫폼 도구가 이미 openbao-platform·eso-platform 을 쓰고 있어 이름이 겹치고(2026-11-24 실측),
     * 플랫폼 테넌트 앱(포털)의 네임스페이스·비밀값 스토어·검증 정책은 telos-gitops 와 Ansible 이 만든다(5-5 P7). 앱 네임스페이스 단계도 같은 목록을 쓴다.
     * 프로비저너의 Management 권한(네임스페이스 생성 없음)을 넓히지 않기 위해서다
     */
    fun tenantObjectTargetsOf(tenant: TenantSpec): List<String> = targetsOf(tenant).filter { it != managementCluster }

    /** CI 자동 배포 환경 (telos-build-sources DEPLOY_ENV). 테넌트 값이 있으면 그 첫 항목 */
    fun deployEnvOf(tenant: TenantSpec): String = if (tenant.targetClusters == null) deployEnvCluster else targetsOf(tenant).first()

    /** 대상 클러스터 테넌트 인증서 출처 (설정 값 issuer|external) */
    enum class TenantTlsSource {
        /** 대상 클러스터 cert-manager Certificate (ClusterIssuer telos-ca). 로컬 프로필 */
        ISSUER,

        /** Management 가 발급해 OpenBao 로 보낸 인증서를 ExternalSecret(스토어 openbao-gateway)으로 받는다. nhncloud 프로필 */
        EXTERNAL,
    }

    companion object {
        /** 플랫폼 예약 테넌트 (design.md §3.15) */
        const val PLATFORM_TENANT = "platform"
    }
}
