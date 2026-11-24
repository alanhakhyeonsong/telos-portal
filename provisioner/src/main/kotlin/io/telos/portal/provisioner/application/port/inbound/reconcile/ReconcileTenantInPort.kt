package io.telos.portal.provisioner.application.port.inbound.reconcile

import io.telos.portal.provisioner.domain.model.ReconcileReport
import io.telos.portal.provisioner.domain.model.TenantId

/** 테넌트 대조 (5-4 계획서 A): 팀 그룹, 레지스트리, 비밀 저장소, 대상 클러스터, 빌드 네임스페이스, GitOps 저장소 */
interface ReconcileTenantInPort {
    /**
     * dryRun 이면 차이만 보고하고 적용하지 않는다. 실패는 예외가 아니라 보고서의 failure 로 알린다.
     * 실패한 단계 뒤는 건너뛰고 앞 단계에서 적용한 것은 되돌리지 않는다
     */
    fun reconcile(
        tenant: TenantId,
        dryRun: Boolean,
    ): ReconcileReport
}
