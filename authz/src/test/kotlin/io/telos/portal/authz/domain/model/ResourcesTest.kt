package io.telos.portal.authz.domain.model

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import io.telos.portal.authz.domain.exception.InvalidResourceException
import org.junit.jupiter.api.Test

class ResourcesTest {
    @Test
    fun `TRN 은 팀 리소스면 팀이 구체 값, 플랫폼 리소스면 팀 자리에 별표`() {
        Trn.parse("trn:telos:alpha:team-a:app/web") shouldBe Trn.of("alpha", "team-a", "app", "web")
        Trn.parse("trn:telos:alpha:team-a:app/web").teamResource shouldBe true
        Trn.parse("trn:telos:mgmt:*:platform/tenants").teamResource shouldBe false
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

    @Test
    fun `TRN 은 팩토리로만 만들고 같은 규칙을 지킨다`() {
        shouldThrow<InvalidResourceException> { Trn.of("alpha", "*", "app", "web") }
        shouldThrow<InvalidResourceException> { Trn.of("alpha", "team-a", "app", "") }
        Trn.of("a".repeat(63), "team-a", "app", "web").cluster.length shouldBe 63
        shouldThrow<InvalidResourceException> { Trn.of("a".repeat(64), "team-a", "app", "web") }
    }

    @Test
    fun `팀 ID 는 만들 때 RFC 1123 라벨 42자 이하를 검사한다`() {
        TenantId("a".repeat(42)).value.length shouldBe 42
        listOf("", "a".repeat(43), "Team", "team_a", "-team", "team-").forEach {
            shouldThrow<InvalidResourceException> { TenantId(it) }
            TenantId.parseOrNull(it) shouldBe null
        }
    }

    @Test
    fun `환경 대응표는 클러스터 ID 형식과 논리 환경 어휘만 받는다 (ADR 0031)`() {
        val stages = EnvironmentStages.of(mapOf("alpha-kr1" to "alpha", "mgmt-kr1" to "mgmt"))
        stages.stageOf("alpha-kr1") shouldBe "alpha"
        stages.stageOf("beta-kr1") shouldBe null
        EnvironmentStages.of(emptyMap()).entries shouldBe emptyMap()
        shouldThrow<IllegalArgumentException> { EnvironmentStages.of(mapOf("alpha-kr1" to "development")) }
        shouldThrow<IllegalArgumentException> { EnvironmentStages.of(mapOf("Alpha_KR1" to "alpha")) }
        shouldThrow<IllegalArgumentException> { EnvironmentStages.of(mapOf("" to "alpha")) }
    }
}
