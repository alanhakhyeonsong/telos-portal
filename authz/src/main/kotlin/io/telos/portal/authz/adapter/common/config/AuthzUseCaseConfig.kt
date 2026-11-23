package io.telos.portal.authz.adapter.common.config

import io.telos.portal.authz.application.service.ResolvePrincipalUseCase
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

/** 유스케이스 조립. application 계층은 Spring 을 모르므로 여기서 빈으로 만든다 */
@Configuration(proxyBeanMethods = false)
class AuthzUseCaseConfig {
    @Bean
    fun resolvePrincipalUseCase() = ResolvePrincipalUseCase()
}
