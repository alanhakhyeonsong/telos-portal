package io.telos.portal.provisioner.adapter.reconcile.restIn

import io.telos.portal.provisioner.application.port.outbound.lock.ApplyLockOutPort
import io.telos.portal.provisioner.domain.exception.ReconcileInProgressException
import org.springframework.beans.factory.ObjectProvider
import org.springframework.stereotype.Component
import java.util.concurrent.locks.ReentrantLock

/**
 * 대조 적용(dryRun=false)을 한 번에 하나로 묶는다. 기다리지 않고 바로 409 RECONCILE_IN_PROGRESS 다. 드라이런은 읽기만 해서 막지 않는다.
 * 두 겹이다. 이 JVM 안 겹침은 잠금(같은 Pod 의 두 요청은 Lease 보유자 이름이 같다), 실행 사이(로컬 make provision, 클러스터 안 Pod,
 * 롤아웃 중 겹친 Pod)는 적용 잠금 포트(Lease telos-provisioner-apply, 계획 provisioner-in-cluster)다.
 * 적용 잠금 포트는 프로비저너가 이 실행에 있고 Lease 가 켜졌을 때만 있다. 원격 프로비저너를 부르는 BFF 는 원격 쪽이 Lease 를 잡는다
 */
@Component
class ReconcileGate(
    private val locks: ObjectProvider<ApplyLockOutPort>,
) {
    // inline 이라 컨트롤러에 람다 메서드가 생기지 않는다(ArchUnit 은 그 반환 타입을 컨트롤러 응답으로 본다)
    @PublishedApi
    internal val lock = ReentrantLock()

    @PublishedApi
    internal fun applyLock(): ApplyLockOutPort? = locks.ifAvailable

    final inline fun <T> apply(
        dryRun: Boolean,
        work: () -> T,
    ): T {
        if (dryRun) return work()
        if (!lock.tryLock()) throw ReconcileInProgressException()
        try {
            val held = applyLock()?.acquire()
            try {
                return work()
            } finally {
                held?.close()
            }
        } finally {
            lock.unlock()
        }
    }
}
