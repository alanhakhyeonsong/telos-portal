package io.telos.portal.authz.application

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.shouldBe
import io.telos.portal.authz.application.port.inbound.me.IdentityClaims
import io.telos.portal.authz.application.service.ResolvePrincipalUseCase
import io.telos.portal.authz.domain.exception.InvalidIdentityException
import io.telos.portal.authz.domain.model.PlatformRole
import io.telos.portal.authz.domain.model.TenantId

class ResolvePrincipalUseCaseTest :
    BehaviorSpec({
        val useCase = ResolvePrincipalUseCase()

        Given("팀 그룹, 운영자 그룹, 기계 그룹, 기본 그룹이 섞인 클레임") {
            val claims =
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
                )
            When("신원을 해석하면") {
                val p = useCase.resolve(claims)
                Then("tenant 그룹은 정렬된 팀, 운영자 그룹은 플랫폼 역할이 되고 나머지는 무시한다") {
                    p.teams shouldBe listOf(TenantId("team-a"), TenantId("team-b"))
                    p.platformRoles shouldBe setOf(PlatformRole.OPERATOR)
                }
            }
        }

        Given("형식이 틀린 팀 그룹 이름 (빈 이름, 대문자·밑줄, 43자)") {
            val claims =
                IdentityClaims("s", "u", listOf("tenant-", "tenant-Team_A", "tenant-${"a".repeat(43)}", "tenant-${"b".repeat(42)}"))
            When("신원을 해석하면") {
                val p = useCase.resolve(claims)
                Then("틀린 이름은 버리고 42자 이름은 남긴다") {
                    p.teams shouldBe listOf(TenantId("b".repeat(42)))
                }
            }
        }

        Given("그룹이 없는 클레임") {
            When("신원을 해석하면") {
                val p = useCase.resolve(IdentityClaims("s", "u", emptyList()))
                Then("팀도 역할도 없다") {
                    p.teams shouldBe emptyList()
                    p.platformRoles shouldBe emptySet()
                }
            }
        }

        Given("subject 나 사용자 이름이 비었다") {
            Then("InvalidIdentityException 으로 거부한다") {
                shouldThrow<InvalidIdentityException> { useCase.resolve(IdentityClaims(null, "u", emptyList())) }
                shouldThrow<InvalidIdentityException> { useCase.resolve(IdentityClaims("s", " ", emptyList())) }
            }
        }
    })
