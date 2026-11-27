package io.telos.portal.web

import io.micrometer.observation.ObservationPredicate
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.http.server.observation.ServerRequestObservationContext

/**
 * 관측에서 프로브 요청을 뺀다 (계획 portal-observe-mgmt-delivery B1).
 * kubelet 이 /healthz·/readyz 를 몇 초마다 부르므로 그대로 두면 트레이스 저장소와 http_server_requests 지표가 프로브로 채워진다.
 * 관측 화면 지표 패널도 프로브 URI 를 빼고 그린다(계획서 observe API 설계)
 */
@Configuration(proxyBeanMethods = false)
class ObservationConfig {
    @Bean
    fun skipProbeObservations(): ObservationPredicate =
        ObservationPredicate { _, context ->
            !(context is ServerRequestObservationContext && context.carrier?.requestURI in PROBE_PATHS)
        }

    private companion object {
        val PROBE_PATHS = setOf("/healthz", "/readyz")
    }
}
