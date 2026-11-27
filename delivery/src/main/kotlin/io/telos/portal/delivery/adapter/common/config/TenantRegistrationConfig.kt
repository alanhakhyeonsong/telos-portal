package io.telos.portal.delivery.adapter.common.config

import io.telos.portal.authz.adapter.common.web.ResourceNames
import io.telos.portal.authz.domain.model.Stages
import io.telos.portal.delivery.DeliveryPollEnabled
import io.telos.portal.delivery.application.service.support.TenantRegistrationSettings
import io.telos.portal.delivery.domain.model.BuildQuota
import io.telos.portal.delivery.domain.model.EnvironmentId
import io.telos.portal.delivery.domain.model.GitRepository
import io.telos.portal.delivery.domain.model.QuotaPreset
import org.springframework.boot.context.properties.ConfigurationProperties
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

/**
 * 팀 등록 설정 (계획 portal-tenant-registration). 카탈로그 저장소, App slug, 빌드 쿼터 프리셋은 telos.portal.tenant-registration 이고,
 * 배포 대상 클러스터는 대응표 telos.portal.environments 에서 논리 환경이 mgmt 가 아닌 CLUSTER_ID 다(ADR 0031). 값이 틀리면 기동이 멈춘다
 */
@Configuration(proxyBeanMethods = false)
@DeliveryPollEnabled
@EnableConfigurationProperties(TenantRegistrationProperties::class)
class TenantRegistrationConfig {
    @Bean
    fun tenantRegistrationSettings(
        props: TenantRegistrationProperties,
        names: ResourceNames,
    ): TenantRegistrationSettings {
        require(
            props.catalogRepository.isNotBlank(),
        ) { "telos.portal.tenant-registration.catalog-repository 가 없다 (예: <owner>/telos-gitops)" }
        return TenantRegistrationSettings(
            catalogRepository = GitRepository.parse(props.catalogRepository),
            portalAppSlug = props.portalAppSlug,
            provisionerAppSlug = props.provisionerAppSlug.ifBlank { null },
            quotaPresets =
                props.quotaPresets.map {
                    QuotaPreset(it.name, BuildQuota(it.pods, it.requestsCpu, it.requestsMemory, it.limitsMemory))
                },
            targetClusters =
                names
                    .environments()
                    .filterValues { it != Stages.MANAGEMENT }
                    .keys
                    .sorted()
                    .map(::EnvironmentId),
        )
    }
}

/**
 * telos.portal.tenant-registration (portal-deploy, portal-local 공통 값과 클러스터 프로필의 App slug).
 * 쿼터 프리셋 처음 값: small = team-sample·team-prove, medium = platform (계획 API 계약). 더 큰 값은 ci-build 노드 용량을 실측한 뒤 더한다
 */
@ConfigurationProperties("telos.portal.tenant-registration")
data class TenantRegistrationProperties(
    /** 플랫폼 카탈로그 저장소 owner/name */
    val catalogRepository: String = "",
    /** 포털 GitHub App slug (telos-portal-<프로필>) */
    val portalAppSlug: String = "",
    /** 프로비저너 GitHub App slug (telos-provisioner-<프로필>). 비면 설치 링크 대신 안내 문구다 */
    val provisionerAppSlug: String = "",
    val quotaPresets: List<QuotaPresetProperties> = emptyList(),
) {
    data class QuotaPresetProperties(
        val name: String,
        val pods: String,
        val requestsCpu: String,
        val requestsMemory: String,
        val limitsMemory: String,
    )
}
