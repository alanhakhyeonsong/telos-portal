package io.telos.portal.provisioner.domain.model

/** 테넌트 원하는 상태 (telos-gitops/tenants/<id>.yaml, design.md §3.15.2). */
data class TenantSpec(
    val id: TenantId,
    /** 테넌트 GitOps 저장소 주소. 없으면 GitOps·앱 단계는 건너뛴다 */
    val gitopsRepo: String?,
    /**
     * 테넌트 파일 deploy.targetClusters (5-5 P7, D4). 첫 항목이 CI 자동 배포 환경이다. 없으면 프로필 값.
     * 검사(알려진 클러스터, Management 는 플랫폼 테넌트만)는 ProvisionerSettings.targetsOf 가 한다
     */
    val targetClusters: List<String>? = null,
)

/** 앱 원하는 상태 (테넌트 GitOps 저장소 apps/<app>/app.yaml). */
data class AppSpec(
    val tenant: TenantId,
    val name: AppName,
    val owners: List<String>,
    /** 배포 대상 CLUSTER_ID 목록 (environments[].clusterId) */
    val clusters: List<String>,
    /** 소스 저장소 주소 (D2 source.repo). 없으면 소스 저장소 단계는 건너뛴다 */
    val sourceRepo: String?,
    /** 저장소 안 Jenkinsfile 경로 (source.jenkinsfile, 기본 Jenkinsfile). 한 저장소에 앱이 여럿이면 앱마다 다르다 (5-5 D3) */
    val jenkinsfile: String = DEFAULT_JENKINSFILE,
) {
    companion object {
        const val DEFAULT_JENKINSFILE = "Jenkinsfile"
    }
}
