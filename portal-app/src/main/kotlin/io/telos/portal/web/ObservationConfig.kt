package io.telos.portal.web

import io.micrometer.observation.ObservationPredicate
import jakarta.servlet.http.HttpServletRequest
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.http.server.observation.ServerRequestObservationContext
import org.springframework.web.context.request.RequestContextHolder
import org.springframework.web.context.request.ServletRequestAttributes

/**
 * 관측에서 프로브 요청을 뺀다 (계획 portal-observe-mgmt-delivery B1).
 * kubelet 이 /healthz·/readyz 를 몇 초마다 부르므로 그대로 두면 트레이스 저장소와 http_server_requests 지표가 프로브로 채워진다.
 * 서버 관측만 빼면 Spring Security 관측(security filterchain before/after)이 부모 없는 트레이스로 남는다(2026-11-27 관측 탭 실측).
 * 그래서 요청 범위 안의 모든 관측을 요청 경로로 판정한다. 요청 속성은 보안 필터보다 앞선 RequestContextFilter 가 둔다
 */
@Configuration(proxyBeanMethods = false)
class ObservationConfig {
    @Bean
    fun skipProbeObservations(): ObservationPredicate =
        ObservationPredicate { _, context ->
            val request = (context as? ServerRequestObservationContext)?.carrier ?: currentRequest()
            request?.requestURI !in PROBE_PATHS
        }

    private fun currentRequest(): HttpServletRequest? = (RequestContextHolder.getRequestAttributes() as? ServletRequestAttributes)?.request

    private companion object {
        val PROBE_PATHS = setOf("/healthz", "/readyz")
    }
}
