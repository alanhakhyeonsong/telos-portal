package io.telos.portal.authz.application

import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import io.telos.portal.authz.application.port.inbound.members.MemberResult
import io.telos.portal.authz.application.port.outbound.policy.PolicySourceOutPort
import io.telos.portal.authz.application.service.TeamMembersUseCase
import io.telos.portal.authz.application.service.support.PolicyStore
import io.telos.portal.authz.application.service.support.PolicyValidator
import io.telos.portal.authz.application.support.FakeConditions
import io.telos.portal.authz.application.support.PolicyFixtures
import io.telos.portal.authz.domain.exception.InvalidPolicyException
import io.telos.portal.authz.domain.model.Grant
import io.telos.portal.authz.domain.model.Subject
import io.telos.portal.authz.domain.model.SubjectKind
import io.telos.portal.authz.domain.model.TenantId

class TeamMembersUseCaseTest :
    BehaviorSpec({
        fun useCase(source: PolicySourceOutPort) =
            TeamMembersUseCase(PolicyStore(source, PolicyValidator(FakeConditions)).also { it.reload() })

        Given("team-a 바인딩: 그룹 viewer, dev·rm·admin, 같은 사용자에 두 번 건 바인딩과 제한 정책") {
            val limit = PolicyFixtures.deny("no-prod-logs", listOf("runtime:ReadLogs"), listOf("trn:telos:prod:*:app/*"))
            val extra = listOf(Grant("viewer", listOf("no-prod-logs"), listOf(Subject(SubjectKind.USER, "dev"))))
            val members = useCase(mockk { every { read() } returns PolicyFixtures.set(listOf(limit), extra) })

            When("team-a 구성원을 읽으면") {
                val r = members.members(TenantId("team-a"))
                Then("높은 역할부터, 같은 대상은 역할·제한 정책을 모으고, 다른 팀·플랫폼 바인딩은 없다") {
                    r.policyRevision shouldBe "test"
                    r.teamGroup shouldBe "tenant-team-a"
                    r.members shouldBe
                        listOf(
                            MemberResult(SubjectKind.USER, "admin", listOf("team-admin"), emptyList()),
                            MemberResult(SubjectKind.USER, "rm", listOf("release-manager"), emptyList()),
                            MemberResult(SubjectKind.USER, "dev", listOf("developer", "viewer"), listOf("no-prod-logs")),
                            MemberResult(SubjectKind.GROUP, "tenant-team-a", listOf("viewer"), emptyList()),
                        )
                    r.roles.map { it.name } shouldBe listOf("team-admin", "release-manager", "developer", "viewer")
                    r.roles.last().inherits shouldBe null
                }
            }

            When("바인딩이 없는 팀을 읽으면") {
                Then("빈 목록이다") { members.members(TenantId("team-z")).members shouldBe emptyList() }
            }
        }

        Given("정책을 한 번도 읽지 못했다") {
            val members = useCase(mockk { every { read() } throws InvalidPolicyException("없음") })
            When("구성원을 읽으면") {
                Then("revision 없이 빈 목록이다") {
                    val r = members.members(TenantId("team-a"))
                    r.policyRevision shouldBe null
                    r.members shouldBe emptyList()
                }
            }
        }
    })
