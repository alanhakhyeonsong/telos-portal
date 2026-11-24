package io.telos.portal.provisioner.adapter.reconcile.restIn

import io.telos.portal.provisioner.domain.exception.ReconcileInProgressException
import org.springframework.stereotype.Component
import java.util.concurrent.locks.ReentrantLock

/**
 * 포털 API 의 대조 적용(dryRun=false)을 한 번에 하나로 묶는다. 기다리지 않고 바로 409 RECONCILE_IN_PROGRESS 다.
 * 드라이런은 읽기만 해서 막지 않는다. 범위는 이 JVM 하나다(make provision 같은 다른 실행과는 묶이지 않는다. 포털 복제본을 늘리면 다시 정한다)
 */
@Component
class ReconcileGate {
    // inline 이라 컨트롤러에 람다 메서드가 생기지 않는다(ArchUnit 은 그 반환 타입을 컨트롤러 응답으로 본다)
    @PublishedApi
    internal val lock = ReentrantLock()

    final inline fun <T> apply(
        dryRun: Boolean,
        work: () -> T,
    ): T {
        if (dryRun) return work()
        if (!lock.tryLock()) throw ReconcileInProgressException()
        try {
            return work()
        } finally {
            lock.unlock()
        }
    }
}
