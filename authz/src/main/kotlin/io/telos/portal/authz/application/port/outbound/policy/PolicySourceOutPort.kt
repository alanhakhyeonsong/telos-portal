package io.telos.portal.authz.application.port.outbound.policy

import io.telos.portal.authz.domain.model.PolicySet

/**
 * 정책 원본 읽기 (5-5 P3). Management 배포는 Argo CD 가 telos-gitops/iam 을 넣은 ConfigMap 마운트,
 * 로컬 개발은 작업 사본 디렉토리다. 형식 오류는 InvalidPolicyException 으로 알린다
 */
interface PolicySourceOutPort {
    /** 원본 전체를 읽는다. revision 은 내용 해시다. 읽지 못하거나 형식이 틀리면 InvalidPolicyException */
    fun read(): PolicySet
}
