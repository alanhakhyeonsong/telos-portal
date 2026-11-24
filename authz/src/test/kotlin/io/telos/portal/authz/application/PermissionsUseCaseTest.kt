package io.telos.portal.authz.application

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import io.telos.portal.authz.application.port.outbound.policy.PolicySourceOutPort
import io.telos.portal.authz.application.service.PermissionsUseCase
import io.telos.portal.authz.application.service.support.PolicyEvaluator
import io.telos.portal.authz.application.service.support.PolicyStore
import io.telos.portal.authz.application.service.support.PolicyValidator
import io.telos.portal.authz.application.support.FakeConditions
import io.telos.portal.authz.application.support.PolicyFixtures
import io.telos.portal.authz.domain.exception.InvalidPolicyException
import io.telos.portal.authz.domain.exception.InvalidResourceException

class PermissionsUseCaseTest :
    BehaviorSpec({
        val dev = PolicyFixtures.user("dev", "team-a")

        fun useCase(source: PolicySourceOutPort): PermissionsUseCase {
            val store = PolicyStore(source, PolicyValidator(FakeConditions)).also { it.reload() }
            return PermissionsUseCase(store, PolicyEvaluator(FakeConditions))
        }

        Given("정책이 적재됐다") {
            val permissions = useCase(mockk { every { read() } returns PolicyFixtures.set() })

            When("같은 리소스를 두 번 넣고 물으면") {
                val r = "trn:telos:alpha:team-a:app/web"
                val result = permissions.permissions(dev, listOf(r, r))
                Then("한 번만 판정하고 그 종류의 버튼 액션을 허용·거부로 나눈다") {
                    result.policyRevision shouldBe "test"
                    result.resources.size shouldBe 1
                    result.resources[0].allowed shouldContain "deploy:Rollback"
                    result.resources[0].denied shouldContain "repo:Connect"
                }
            }

            When("리소스가 50개면") {
                val many = (1..50).map { "trn:telos:alpha:team-a:app/a$it" }
                Then("상한 안이라 판정한다") { permissions.permissions(dev, many).resources.size shouldBe 50 }
            }

            When("리소스가 51개거나 TRN 형식이 틀리면") {
                Then("InvalidResourceException") {
                    shouldThrow<InvalidResourceException> {
                        permissions.permissions(dev, (1..51).map { "trn:telos:alpha:team-a:app/a$it" })
                    }
                    shouldThrow<InvalidResourceException> { permissions.permissions(dev, listOf("arn:aws:s3:::bucket")) }
                }
            }
        }

        Given("정책을 한 번도 읽지 못했다") {
            val permissions = useCase(mockk { every { read() } throws InvalidPolicyException("없음") })
            When("권한을 물으면") {
                val result = permissions.permissions(dev, listOf("trn:telos:alpha:team-a:app/web"))
                Then("모든 제품이 꺼지고 모든 액션이 거부된다") {
                    result.policyRevision shouldBe null
                    result.products.values.toSet() shouldBe setOf(false)
                    result.resources[0].allowed shouldBe emptyList()
                }
            }
        }
    })
