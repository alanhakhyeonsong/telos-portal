package io.telos.portal.provisioner

import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression

/**
 * 인증 없는 관리 API(/internal/provisioner, make provision 전용)는 프로비저너가 켜져 있고 telos.provisioner.admin-api-enabled=true 일 때만 연다.
 * 포털 BFF 와 함께 프로비저너를 켠 실행(make portal-dev PROVISIONER=true)에서는 닫는다. 같은 127.0.0.1 포트에서 브라우저 세션과
 * 인증 없는 쓰기 API 가 섞이지 않게 하고, 운영자 대조는 인가를 거치는 /api/platform 으로 한다 (5-5 P5g)
 */
@Target(AnnotationTarget.CLASS, AnnotationTarget.FUNCTION)
@Retention(AnnotationRetention.RUNTIME)
@ConditionalOnExpression("'\${telos.provisioner.openbao-url:}' != '' and '\${telos.provisioner.admin-api-enabled:false}' == 'true'")
annotation class ProvisionerAdminApiEnabled
