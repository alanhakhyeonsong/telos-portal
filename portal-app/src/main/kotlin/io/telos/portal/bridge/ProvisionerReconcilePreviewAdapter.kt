package io.telos.portal.bridge

import io.telos.portal.delivery.DeliveryPollEnabled
import io.telos.portal.delivery.application.port.outbound.reconcile.ReconcilePreview
import io.telos.portal.delivery.application.port.outbound.reconcile.ReconcilePreviewFailure
import io.telos.portal.delivery.application.port.outbound.reconcile.TenantReconcilePreviewOutPort
import io.telos.portal.delivery.domain.model.TenantId
import io.telos.portal.provisioner.application.port.inbound.reconcile.ReconcileTenantInPort
import io.telos.portal.provisioner.domain.exception.DomainException
import io.telos.portal.provisioner.domain.exception.ProvisionerErrorCode
import org.springframework.beans.factory.ObjectProvider
import org.springframework.stereotype.Component
import io.telos.portal.provisioner.domain.model.TenantId as ProvisionerTenantId

/**
 * 도메인 모듈 사이 연결 (조립 모듈): delivery 의 TenantReconcilePreviewOutPort 를 provisioner 의 ReconcileTenantInPort 로 잇는다.
 * 도메인 모듈끼리 직접 의존하지 않으므로(delivery 는 provisioner 를 모른다) 이 어댑터는 두 모듈을 모두 아는 portal-app 에 둔다.
 * 프로비저너 테넌트 대조 InPort 를 드라이런으로 부른다 (PlatformReconcileController 와 같이 ObjectProvider.ifAvailable).
 * InPort 구현은 같은 JVM 의 프로비저너(로컬 개발)이거나 원격 프로비저너(RemoteProvisionerAdapter, remote-url)다. 둘 다 없으면 available 이 false 다.
 * 원격 프로비저너에 닿지 않으면(PROVISIONER_UNAVAILABLE) 점검 실패로 넘겨 등록 상태가 로컬 실행 명령을 보이게 한다.
 * 드라이런은 상태를 바꾸지 않아 적용 직렬화(ReconcileGate)를 거치지 않는다
 */
@Component
@DeliveryPollEnabled
class ProvisionerReconcilePreviewAdapter(
    private val tenants: ObjectProvider<ReconcileTenantInPort>,
) : TenantReconcilePreviewOutPort {
    override fun available(): Boolean = tenants.ifAvailable != null

    override fun preview(tenant: TenantId): ReconcilePreview {
        val port = checkNotNull(tenants.ifAvailable) { "이 실행에는 프로비저너가 없다" }
        val report =
            try {
                port.reconcile(ProvisionerTenantId(tenant.value), true)
            } catch (e: DomainException) {
                if (e.code == ProvisionerErrorCode.PROVISIONER_UNAVAILABLE) throw IllegalStateException("프로비저너에 닿지 않는다", e)
                // 카탈로그 데이터 오류(CATALOG_INVALID)처럼 보고서 대신 예외로 끝나는 경우. 메시지는 프로비저너가 쓴 문장이다
                return ReconcilePreview(false, ReconcilePreviewFailure(TENANT, e.code.name, e.message ?: e.code.name))
            }
        val failure = report.failure?.let { ReconcilePreviewFailure(it.step.name, it.code.name, it.message) }
        return ReconcilePreview(report.changed, failure)
    }

    private companion object {
        const val TENANT = "TENANT"
    }
}
