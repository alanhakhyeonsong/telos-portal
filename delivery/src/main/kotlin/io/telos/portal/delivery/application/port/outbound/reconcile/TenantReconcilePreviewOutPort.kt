package io.telos.portal.delivery.application.port.outbound.reconcile

import io.telos.portal.delivery.domain.model.TenantId

/**
 * 테넌트 대조 드라이런 (등록 상태 RECONCILE 단계, 계획 portal-tenant-registration TR-a).
 * 같은 JVM 의 프로비저너를 부를지 원격 프로비저너를 부를지는 구현이 정한다(provisioner-in-cluster 뒤에도 유스케이스는 바뀌지 않는다).
 * 구현은 조립 모듈 portal-app 에 있다(도메인 모듈끼리 직접 의존하지 않는다)
 */
interface TenantReconcilePreviewOutPort {
    /** 이 실행에서 대조 드라이런을 할 수 있으면 true (Management 포털에는 프로비저너가 없다) */
    fun available(): Boolean

    /** 드라이런 결과. available 이 false 면 IllegalStateException. 대조 실패는 예외가 아니라 결과의 failure 다 */
    fun preview(tenant: TenantId): ReconcilePreview
}
