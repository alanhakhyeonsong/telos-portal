package io.telos.portal.authz.application

import io.kotest.matchers.shouldBe
import io.telos.portal.authz.application.port.outbound.policy.PolicySourceOutPort
import io.telos.portal.authz.application.service.support.PolicyStore
import io.telos.portal.authz.application.service.support.PolicyValidator
import io.telos.portal.authz.application.support.FakeConditions
import io.telos.portal.authz.application.support.PolicyFixtures
import io.telos.portal.authz.domain.exception.InvalidPolicyException
import io.telos.portal.authz.domain.model.PolicySet
import io.telos.portal.authz.domain.model.Role
import org.junit.jupiter.api.Test

class PolicyStoreTest {
    private var next: () -> PolicySet = { PolicyFixtures.set().copy(revision = "r1") }
    private val store =
        PolicyStore(
            object : PolicySourceOutPort {
                override fun read() = next()
            },
            PolicyValidator(FakeConditions),
        )

    @Test
    fun `처음에는 정책이 없고(fail closed), 읽으면 바뀐다`() {
        store.current() shouldBe null
        store.reload().changed shouldBe true
        store.current()!!.revision shouldBe "r1"
        store.reload().changed shouldBe false
    }

    @Test
    fun `규칙에 어긋나거나 읽지 못하면 이전 정책을 유지한다`() {
        store.reload()
        next = { PolicyFixtures.set().copy(revision = "r2", roles = PolicyFixtures.roles + ("x" to Role("x", "nope", emptyList()))) }
        val bad = store.reload()
        bad.changed shouldBe false
        bad.revision shouldBe "r1"
        bad.errors.size shouldBe 1
        next = { throw InvalidPolicyException("정책 디렉토리가 없다") }
        store.reload().errors shouldBe listOf("정책 디렉토리가 없다")
        store.current()!!.revision shouldBe "r1"
    }

    @Test
    fun `한 번도 읽지 못했으면 계속 없다`() {
        next = { throw InvalidPolicyException("없음") }
        store.reload().revision shouldBe null
        store.current() shouldBe null
    }
}
