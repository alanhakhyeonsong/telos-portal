package io.telos.portal.observe.adapter.common.config

import io.telos.portal.common.loki.LokiClient
import io.telos.portal.common.prometheus.PrometheusClient
import io.telos.portal.common.tempo.TempoClient
import io.telos.portal.observe.ObserveQueryEnabled
import org.springframework.beans.factory.annotation.Value
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

/**
 * 관측 백엔드 클라이언트 (Management 클러스터 안 Service, 인증 없음). 주소는 telos.portal.observe.{prometheus,loki,tempo}-url.
 * 세 주소를 함께 둔다(하나라도 비면 기동 때 실패한다). 조회는 범위 라벨이 붙은 고정 질의뿐이다
 */
@Configuration(proxyBeanMethods = false)
@ObserveQueryEnabled
class ObserveBackendConfig {
    @Bean
    fun prometheusClient(
        @Value("\${telos.portal.observe.prometheus-url}") url: String,
    ) = PrometheusClient(url)

    @Bean
    fun lokiClient(
        @Value("\${telos.portal.observe.loki-url}") url: String,
    ) = LokiClient(required(url, "loki-url"))

    @Bean
    fun tempoClient(
        @Value("\${telos.portal.observe.tempo-url}") url: String,
    ) = TempoClient(required(url, "tempo-url"))

    private fun required(
        url: String,
        name: String,
    ): String {
        check(url.isNotBlank()) { "telos.portal.observe.$name 이 비어 있다 (prometheus-url 과 함께 둔다)" }
        return url
    }
}
