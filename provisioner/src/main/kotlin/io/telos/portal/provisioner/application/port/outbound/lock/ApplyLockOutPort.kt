package io.telos.portal.provisioner.application.port.outbound.lock

/**
 * 대조 적용 잠금 (계획 provisioner-in-cluster, Lease telos-provisioner-apply). 로컬 실행과 클러스터 안 실행, 롤아웃 중 겹친 Pod 사이에서
 * 적용을 한 번에 하나로 묶는다. 드라이런은 잠그지 않는다(부르는 쪽이 정한다)
 */
interface ApplyLockOutPort {
    /**
     * 잠금을 잡고 놓는 핸들을 돌려준다. 잡고 있는 동안 주기적으로 갱신한다.
     * 다른 보유자가 있으면 ReconcileInProgressException(보유자 포함), 잠금 저장소를 읽거나 쓰지 못하면 ProvisionerUnavailableException 이다
     */
    fun acquire(): ApplyLock
}
