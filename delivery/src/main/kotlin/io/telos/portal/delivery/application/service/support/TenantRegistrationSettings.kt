package io.telos.portal.delivery.application.service.support

import io.telos.portal.delivery.domain.model.EnvironmentId
import io.telos.portal.delivery.domain.model.GitRepository
import io.telos.portal.delivery.domain.model.QuotaPreset

/**
 * 팀 등록 설정 (telos.portal.tenant-registration, 계획 portal-tenant-registration).
 * catalogRepository 는 플랫폼 카탈로그(telos-gitops)이고 소유자가 새 팀 GitOps 저장소 소유자다(개인 계정, ADR 0002).
 * App slug 는 설치 링크(https://github.com/apps/<slug>/installations/new)에 쓴다. 프로비저너 App slug 가 비면 링크 대신 안내 문구다.
 * targetClusters 는 telos.portal.environments 에서 논리 환경이 mgmt 가 아닌 CLUSTER_ID 다(mgmt 는 platform 테넌트만)
 */
data class TenantRegistrationSettings(
    val catalogRepository: GitRepository,
    val portalAppSlug: String,
    val provisionerAppSlug: String?,
    val quotaPresets: List<QuotaPreset>,
    val targetClusters: List<EnvironmentId>,
) {
    init {
        require(SLUG.matches(portalAppSlug)) { "포털 GitHub App slug 형식이 아니다: $portalAppSlug" }
        require(provisionerAppSlug == null || SLUG.matches(provisionerAppSlug)) { "프로비저너 GitHub App slug 형식이 아니다: $provisionerAppSlug" }
        require(quotaPresets.isNotEmpty()) { "빌드 쿼터 프리셋이 없다 (telos.portal.tenant-registration.quota-presets)" }
        require(quotaPresets.map { it.name }.distinct().size == quotaPresets.size) { "빌드 쿼터 프리셋 이름이 겹친다" }
    }

    fun installLink(slug: String) = "$GITHUB_APPS$slug/installations/new"

    private companion object {
        const val GITHUB_APPS = "https://github.com/apps/"
        val SLUG = Regex("^[a-z0-9][a-z0-9-]{0,62}$")
    }
}
