package io.telos.portal.provisioner.application.port.inbound.reconcile

import io.telos.portal.provisioner.domain.model.ReconcileAllReport

/** 전체 대조 (5-4 계획서 C). make provision 이 부른다 */
interface ReconcileAllInPort {
    /**
     * 모든 테넌트와 그 앱을 대조한다. 테넌트 대조가 실패하면 그 테넌트의 앱만 건너뛰고 나머지는 계속한다.
     * 카탈로그 읽기(테넌트·앱 목록) 실패는 전체를 멈추고 예외로 알린다(InvalidIdentifierException 또는 도구 예외)
     */
    fun reconcileAll(dryRun: Boolean): ReconcileAllReport
}
