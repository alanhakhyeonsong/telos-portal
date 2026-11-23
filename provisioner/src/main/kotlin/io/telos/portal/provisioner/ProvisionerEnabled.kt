package io.telos.portal.provisioner

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty

/**
 * 프로비저너 빈은 telos.provisioner.openbao-url 이 있을 때(프로비저너 로컬 실행)만 켠다.
 * 유스케이스·단계·어댑터가 같은 조건을 쓰도록 하나로 묶었다
 */
@Target(AnnotationTarget.CLASS)
@Retention(AnnotationRetention.RUNTIME)
@ConditionalOnProperty(prefix = "telos.provisioner", name = ["openbao-url"])
annotation class ProvisionerEnabled
