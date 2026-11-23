package io.telos.portal.authz.domain.model

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import io.telos.portal.authz.domain.exception.InvalidResourceException
import org.junit.jupiter.api.Test

class ResourcesTest {
    @Test
    fun `TRN 은 팀 리소스면 팀이 구체 값, 플랫폼 리소스면 팀 자리에 별표`() {
        Trn.parse("trn:telos:alpha:team-a:app/web") shouldBe Trn("alpha", "team-a", "app", "web")
        Trn.parse("trn:telos:mgmt:*:platform/tenants").isTeamResource shouldBe false
        listOf(
            "trn:telos:alpha:*:app/web",
            "trn:telos:alpha:team-a:secret/web",
            "trn:telos:alpha:Team_A:app/web",
            "trn:aws:alpha:team-a:app/web",
            "trn:telos:alpha:team-a:app",
            "trn:telos:alpha:team-a:app/web/extra",
            "trn:telos:mgmt:team-a:platform/tenants",
        ).forEach { shouldThrow<InvalidResourceException> { Trn.parse(it) } }
    }

    @Test
    fun `액션 패턴 - 별표는 자리 하나 전체, Read 는 ReadLogs 와 다르다`() {
        ActionPattern.parse("*:Read").matches(Action.parse("deploy:Read")) shouldBe true
        ActionPattern.parse("*:Read").matches(Action.parse("runtime:ReadLogs")) shouldBe false
        ActionPattern.parse("build:*").matches(Action.parse("build:Cancel")) shouldBe true
        ActionPattern.parse("*").matches(Action.parse("platform:Reconcile")) shouldBe true
        shouldThrow<InvalidResourceException> { Action.parse("build:*") }
        shouldThrow<InvalidResourceException> { Action.parse("build") }
    }

    @Test
    fun `리소스 패턴은 자리마다 값 또는 별표`() {
        val p = TrnPattern.parse("trn:telos:alpha:*:app/*")
        p.matches(Trn.parse("trn:telos:alpha:team-a:app/web")) shouldBe true
        p.matches(Trn.parse("trn:telos:prod:team-a:app/web")) shouldBe false
        p.matches(Trn.parse("trn:telos:alpha:team-a:iam/members")) shouldBe false
    }
}
