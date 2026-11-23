package io.telos.portal.authz.adapter

import io.kotest.assertions.throwables.shouldThrowAny
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.telos.portal.authz.adapter.condition.celOut.CelConditionAdapter
import io.telos.portal.authz.application.port.outbound.condition.ConditionInput
import org.junit.jupiter.api.Test

class CelConditionAdapterTest {
    private val cel = CelConditionAdapter()
    private val input =
        ConditionInput(
            principal = mapOf("username" to "dev", "teams" to listOf("team-a"), "groups" to listOf("tenant-team-a")),
            resource = mapOf("cluster" to "alpha", "team" to "team-a", "type" to "app", "name" to "web"),
            action = mapOf("product" to "deploy", "verb" to "Rollback"),
        )

    @Test
    fun `변수로 판정한다`() {
        cel.evaluate("resource.cluster != 'prod'", input) shouldBe true
        cel.evaluate("resource.team in principal.teams", input) shouldBe true
        cel.evaluate("principal.username == 'admin'", input) shouldBe false
        cel.evaluate("action.verb == 'Rollback' && resource.type == 'app'", input) shouldBe true
    }

    @Test
    fun `문법 오류, 모르는 변수, bool 이 아닌 결과는 적재 때 거부한다`() {
        cel.check("resource.cluster ==") shouldNotBe null
        cel.check("request.ip == '1.2.3.4'") shouldNotBe null
        cel.check("resource.cluster") shouldNotBe null
        cel.check("resource.cluster == 'alpha'") shouldBe null
        cel.check("x".repeat(1001)) shouldNotBe null
    }

    @Test
    fun `평가 오류는 예외 (평가기가 fail closed 로 다룬다)`() {
        shouldThrowAny { cel.evaluate("resource.missing == 'x'", input) }
    }
}
