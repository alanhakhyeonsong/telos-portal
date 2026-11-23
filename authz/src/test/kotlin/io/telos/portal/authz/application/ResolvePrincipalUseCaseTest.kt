package io.telos.portal.authz.application

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import io.telos.portal.authz.application.port.inbound.me.IdentityClaims
import io.telos.portal.authz.application.service.ResolvePrincipalUseCase
import io.telos.portal.authz.domain.exception.InvalidIdentityException
import io.telos.portal.authz.domain.model.PlatformRole
import io.telos.portal.authz.domain.model.TenantId
import org.junit.jupiter.api.Test

class ResolvePrincipalUseCaseTest {
    private val useCase = ResolvePrincipalUseCase()

    @Test
    fun `tenant 그룹은 팀, 운영자 그룹은 플랫폼 역할, 나머지는 무시한다`() {
        val p =
            useCase.resolve(
                IdentityClaims(
                    "sub-1",
                    "dev1",
                    listOf(
                        "tenant-team-b",
                        "/tenant-team-a",
                        "telos-operators",
                        "telos-portal-ci-run",
                        "default-roles-telos",
                        "tenant-team-a",
                    ),
                ),
            )
        p.teams shouldBe listOf(TenantId("team-a"), TenantId("team-b"))
        p.platformRoles shouldBe setOf(PlatformRole.OPERATOR)
    }

    @Test
    fun `형식이 틀린 팀 그룹 이름은 버린다`() {
        val p = useCase.resolve(IdentityClaims("s", "u", listOf("tenant-", "tenant-Team_A", "tenant-${"a".repeat(64)}", "tenant-ok")))
        p.teams shouldBe listOf(TenantId("ok"))
    }

    @Test
    fun `그룹이 없으면 팀도 역할도 없다`() {
        val p = useCase.resolve(IdentityClaims("s", "u", emptyList()))
        p.teams shouldBe emptyList()
        p.platformRoles shouldBe emptySet()
    }

    @Test
    fun `subject 나 사용자 이름이 없으면 거부한다`() {
        shouldThrow<InvalidIdentityException> { useCase.resolve(IdentityClaims(null, "u", emptyList())) }
        shouldThrow<InvalidIdentityException> { useCase.resolve(IdentityClaims("s", " ", emptyList())) }
    }
}
