package io.telos.portal.provisioner.adapter

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import io.telos.portal.provisioner.adapter.reconcile.restIn.ReconcileGate
import io.telos.portal.provisioner.domain.exception.ReconcileInProgressException
import org.junit.jupiter.api.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** 대조 적용은 한 번에 하나, 드라이런은 막지 않는다 (5-5 P5g) */
class ReconcileGateTest {
    @Test
    fun `적용 중에 다른 적용은 바로 거부되고 드라이런은 돈다, 끝나면 다시 적용할 수 있다`() {
        val gate = ReconcileGate()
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
        val gate = ReconcileGate()
        shouldThrow<IllegalStateException> { gate.apply(dryRun = false) { error("boom") } }
        gate.apply(dryRun = false) { 1 } shouldBe 1
    }
}
