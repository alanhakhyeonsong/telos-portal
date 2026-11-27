package io.telos.portal.provisioner.adapter

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import io.telos.portal.provisioner.adapter.reconcile.restIn.ReconcileGate
import io.telos.portal.provisioner.application.port.outbound.lock.ApplyLock
import io.telos.portal.provisioner.application.port.outbound.lock.ApplyLockOutPort
import io.telos.portal.provisioner.domain.exception.ReconcileInProgressException
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.support.StaticListableBeanFactory
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** 대조 적용은 한 번에 하나, 드라이런은 막지 않는다 (5-5 P5g). 적용 잠금 포트가 있으면 실행 사이도 묶는다 (provisioner-in-cluster) */
class ReconcileGateTest {
    private fun gate(lock: ApplyLockOutPort? = null): ReconcileGate {
        val beans = StaticListableBeanFactory()
        if (lock != null) beans.addBean("lock", lock)
        return ReconcileGate(beans.getBeanProvider(ApplyLockOutPort::class.java))
    }

    @Test
    fun `적용 중에 다른 적용은 바로 거부되고 드라이런은 돈다, 끝나면 다시 적용할 수 있다`() {
        val gate = gate()
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        val first =
            thread {
                gate.apply(dryRun = false) {
                    started.countDown()
                    release.await(5, TimeUnit.SECONDS)
                }
            }
        started.await(5, TimeUnit.SECONDS) shouldBe true
        shouldThrow<ReconcileInProgressException> { gate.apply(dryRun = false) { "second" } }
        gate.apply(dryRun = true) { "dry" } shouldBe "dry"
        release.countDown()
        first.join(5000)
        gate.apply(dryRun = false) { "again" } shouldBe "again"
    }

    @Test
    fun `작업이 실패해도 잠금을 푼다`() {
        val gate = gate()
        shouldThrow<IllegalStateException> { gate.apply(dryRun = false) { error("boom") } }
        gate.apply(dryRun = false) { 1 } shouldBe 1
    }

    private class FakeLock(
        var holder: String? = null,
    ) : ApplyLockOutPort {
        val events = mutableListOf<String>()

        override fun acquire(): ApplyLock {
            holder?.let { throw ReconcileInProgressException(it) }
            events += "acquire"
            return ApplyLock { events += "release" }
        }
    }

    @Test
    fun `다른 실행이 적용 잠금을 잡고 있으면 보유자와 함께 409 이고 작업은 돌지 않는다, 드라이런은 잠금을 보지 않는다`() {
        val lock = FakeLock(holder = "local:alice")
        val gate = gate(lock)
        var ran = false
        shouldThrow<ReconcileInProgressException> { gate.apply(dryRun = false) { ran = true } }.holder shouldBe "local:alice"
        ran shouldBe false
        gate.apply(dryRun = true) { "dry" } shouldBe "dry"
        lock.events shouldBe emptyList()
    }

    @Test
    fun `적용 잠금은 작업 앞에서 잡고 실패해도 놓는다`() {
        val lock = FakeLock()
        val gate = gate(lock)
        gate.apply(dryRun = false) { lock.events += "work" }
        shouldThrow<IllegalStateException> { gate.apply(dryRun = false) { error("boom") } }
        lock.events shouldBe listOf("acquire", "work", "release", "acquire", "release")
        // JVM 잠금도 풀려 있다
        gate.apply(dryRun = false) { 1 } shouldBe 1
    }
}
