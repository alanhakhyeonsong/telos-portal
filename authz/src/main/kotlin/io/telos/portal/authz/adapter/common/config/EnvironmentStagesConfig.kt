package io.telos.portal.authz.adapter.common.config

import io.telos.portal.authz.domain.model.EnvironmentStages
import org.springframework.beans.factory.annotation.Value
import org.springframework.boot.context.properties.ConfigurationProperties
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

/** CLUSTER_ID → 논리 환경 대응표 (ADR 0031). 값이 규칙에 맞지 않으면 기동이 멈춘다 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(EnvironmentStagesProperties::class)
class EnvironmentStagesConfig {
    /** 인가가 켜진 실행(policy-dir 있음)에서 대응표가 비어 있으면 모든 환경이 404 가 되므로 기동을 멈춘다 */
    @Bean
    fun environmentStages(
        props: EnvironmentStagesProperties,
        @Value("\${telos.portal.authz.policy-dir:}") policyDir: String,
    ): EnvironmentStages {
        check(policyDir.isBlank() || props.environments.isNotEmpty()) { "telos.portal.environments 가 비어 있다 (ADR 0031, 프로필 설정에 대응표를 둔다)" }
        return EnvironmentStages.of(props.environments)
    }
}

/**
 * telos.portal.environments: 프로필 인벤토리의 stage 와 같게 둔다(make lint 가 대조한다).
 * 예: nhncloud { mgmt-kr1: mgmt, alpha-kr1: alpha }, local { mgmt: mgmt, alpha: alpha }
 */
@ConfigurationProperties("telos.portal")
data class EnvironmentStagesProperties(
    val environments: Map<String, String> = emptyMap(),
)
