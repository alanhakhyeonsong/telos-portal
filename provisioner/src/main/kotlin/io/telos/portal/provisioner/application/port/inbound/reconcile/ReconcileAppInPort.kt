package io.telos.portal.provisioner.application.port.inbound.reconcile

import io.telos.portal.provisioner.domain.model.ReconcileReport

/** 앱 대조 (5-4 계획서 B): 소스 저장소 연결, CI Job, 앱 네임스페이스 */
interface ReconcileAppInPort {
    /**
     * 단계를 차례로 돌린 결과를 돌려준다. 실패는 예외가 아니라 보고서의 failure 로 알린다
     * (테넌트·앱 파일 없음 TENANT_NOT_FOUND, owners 불일치 APP_OWNER_MISMATCH 포함)
     */
    fun reconcile(command: ReconcileAppCommand): ReconcileReport
}
