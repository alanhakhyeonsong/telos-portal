package io.telos.portal.authz

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty

/**
 * 인가 평가기 빈은 telos.portal.authz.policy-dir 이 있을 때만 켠다 (5-5 P3).
 * Management 배포는 Argo CD 가 넣은 ConfigMap 마운트, 로컬 개발은 telos-gitops 작업 사본의 iam/ 이다.
 * 프로비저너만 실행할 때(local 프로필)는 꺼진다
 */
@Target(AnnotationTarget.CLASS)
@Retention(AnnotationRetention.RUNTIME)
@ConditionalOnProperty(prefix = "telos.portal.authz", name = ["policy-dir"])
annotation class AuthzPolicyEnabled
