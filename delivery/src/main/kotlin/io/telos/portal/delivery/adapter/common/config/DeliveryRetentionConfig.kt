package io.telos.portal.delivery.adapter.common.config

import io.telos.portal.delivery.DeliveryEnabled
import io.telos.portal.delivery.application.service.support.RetentionSettings
import org.springframework.boot.context.properties.ConfigurationProperties
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

/** 배포 기록 보관 설정 (2026-11-24 사용자 결정: 1년, 앱·환경별 최근 DEPLOYED 10개는 남긴다) */
@Configuration(proxyBeanMethods = false)
@DeliveryEnabled
@EnableConfigurationProperties(DeliveryRetentionProperties::class)
class DeliveryRetentionConfig {
    @Bean
    fun retentionSettings(props: DeliveryRetentionProperties) = RetentionSettings(props.months, props.keepDeployed)
}

@ConfigurationProperties("telos.portal.delivery.retention")
data class DeliveryRetentionProperties(
    val months: Long = 12,
    val keepDeployed: Int = 10,
)
