package io.telos.portal.web

import io.telos.portal.common.kubernetes.TokenReviewer
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

/**
 * 내부 API 호출자 확인에 쓰는 TokenReview 클라이언트 (클러스터 안 프로비저너, telos.provisioner.caller-auth.enabled).
 * 이 Pod 의 SA(app-platform-portal-provisioner/portal-provisioner)로 묻는다. 권한 tokenreviews create 는 telos-platform 이 준다
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(prefix = "telos.provisioner.caller-auth", name = ["enabled"], havingValue = "true")
class ProvisionerCallerConfig {
    @Bean(destroyMethod = "close")
    @ConditionalOnMissingBean
    fun tokenReviewer(): TokenReviewer = TokenReviewer.inCluster()
}
