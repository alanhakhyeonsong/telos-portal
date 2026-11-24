package io.telos.portal.delivery

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty

/**
 * 배포 기록 빈은 telos.portal.delivery.enabled=true 일 때만 켠다 (5-5 P4).
 * 포털 DB 와 인가 평가기(@AuthzPolicyEnabled)가 있어야 한다. 프로비저너만 실행할 때(local 프로필)는 꺼진다
 */
@Target(AnnotationTarget.CLASS)
@Retention(AnnotationRetention.RUNTIME)
@ConditionalOnProperty(prefix = "telos.portal.delivery", name = ["enabled"], havingValue = "true")
annotation class DeliveryEnabled
