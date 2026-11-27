package io.telos.portal.observe

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty

/**
 * 관측 연계 빈은 telos.portal.observe.enabled=true 일 때만 켠다 (계획 portal-observe-mgmt-delivery).
 * 포털 DB 가 있어야 한다. 프로비저너만 실행할 때(local 프로필)는 꺼진다
 */
@Target(AnnotationTarget.CLASS)
@Retention(AnnotationRetention.RUNTIME)
@ConditionalOnProperty(prefix = "telos.portal.observe", name = ["enabled"], havingValue = "true")
annotation class ObserveEnabled
