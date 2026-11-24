package io.telos.portal.runtime

import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression

/**
 * 런타임 조회 빈은 telos.portal.runtime.kubeconfig 가 비어 있지 않을 때만 켠다 (5-5 P5d).
 * 로컬 개발은 make portal-dev 가 포털 런타임 조회 SA 의 짧은 토큰으로 만든 전용 kubeconfig 를 준다(SA 가 있는 대상 클러스터가 없으면 빈 값).
 * Management 배포(P7)는 대상 클러스터 접근 방식이 정해질 때 바꾼다
 */
@Target(AnnotationTarget.CLASS)
@Retention(AnnotationRetention.RUNTIME)
@ConditionalOnExpression("'\${telos.portal.runtime.kubeconfig:}' != ''")
annotation class RuntimeEnabled
