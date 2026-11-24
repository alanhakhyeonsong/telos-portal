package io.telos.portal.delivery

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty

/**
 * 배포 기록 주기 조회는 telos.portal.delivery.poll.enabled=true 일 때만 켠다 (5-5 P4).
 * 도구 주소와 포털 조회 계정 자격 증명이 있어야 한다(로컬 개발은 make portal-dev 가 준다). 배포 기록 자체(@DeliveryEnabled)도 켜져 있어야 한다
 */
@Target(AnnotationTarget.CLASS)
@Retention(AnnotationRetention.RUNTIME)
@ConditionalOnProperty(prefix = "telos.portal.delivery.poll", name = ["enabled"], havingValue = "true")
annotation class DeliveryPollEnabled
