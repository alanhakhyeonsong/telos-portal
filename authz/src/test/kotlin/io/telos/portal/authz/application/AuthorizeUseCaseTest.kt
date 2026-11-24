package io.telos.portal.authz.application

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import io.telos.portal.authz.application.port.inbound.authorize.AuthorizeQuery
import io.telos.portal.authz.application.port.outbound.audit.AuditEntry
import io.telos.portal.authz.application.port.outbound.audit.AuditOutPort
import io.telos.portal.authz.application.port.outbound.policy.PolicySourceOutPort
import io.telos.portal.authz.application.service.AuthorizeUseCase
import io.telos.portal.authz.application.service.support.PolicyEvaluator
import io.telos.portal.authz.application.service.support.PolicyStore
import io.telos.portal.authz.application.service.support.PolicyValidator
import io.telos.portal.authz.application.support.FakeConditions
import io.telos.portal.authz.application.support.PolicyFixtures
import io.telos.portal.authz.domain.exception.ForbiddenResourceException
import io.telos.portal.authz.domain.exception.InvalidPolicyException
import io.telos.portal.authz.domain.exception.InvalidResourceException
import io.telos.portal.authz.domain.exception.ResourceNotFoundException
import io.telos.portal.authz.domain.model.DecisionReason

/** OutPort(정책 원본, 감사)만 목으로 두고 평가기·저장소는 실제 것을 쓴다 (CLAUDE.md §7 시험 지침) */
class AuthorizeUseCaseTest :
    BehaviorSpec({
        val dev = PolicyFixtures.user("dev", "team-a")

        fun useCase(
            source: PolicySourceOutPort,
            audit: AuditOutPort,
        ): AuthorizeUseCase {
            val store = PolicyStore(source, PolicyValidator(FakeConditions)).also { it.reload() }
            return AuthorizeUseCase(store, PolicyEvaluator(FakeConditions), audit)
        }

        Given("정책이 적재됐다") {
            val source = mockk<PolicySourceOutPort> { every { read() } returns PolicyFixtures.set() }
            val audit = mockk<AuditOutPort>(relaxed = true)
            val authorize = useCase(source, audit)

            When("자기 팀 Alpha 앱 롤백을 판정하면") {
                val entry = slot<AuditEntry>()
                every { audit.record(capture(entry)) } returns Unit
                val d = authorize.authorize(AuthorizeQuery(dev, "deploy:Rollback", "trn:telos:alpha:team-a:app/web", "t1"))
                Then("허용하고 판정을 감사 기록에 남긴다") {
                    d.reason shouldBe DecisionReason.ALLOW
                    entry.captured.decision shouldBe "ALLOW"
                    entry.captured.requestId shouldBe "t1"
                    entry.captured.policyRevision shouldBe "test"
                }
            }

            When("다른 팀 리소스를 판정하면") {
                val d = authorize.authorize(AuthorizeQuery(dev, "deploy:Read", "trn:telos:alpha:team-b:app/web", "t2"))
                Then("OTHER_TEAM 이다 (API 는 404)") { d.reason shouldBe DecisionReason.OTHER_TEAM }
            }

            When("액션 형식이 틀리면") {
                val entry = slot<AuditEntry>()
                every { audit.record(capture(entry)) } returns Unit
                Then("InvalidResourceException 을 던지고 INVALID 로 남긴다") {
                    shouldThrow<InvalidResourceException> {
                        authorize.authorize(AuthorizeQuery(dev, "deploy", "trn:telos:alpha:team-a:app/web", "t3"))
                    }
                    entry.captured.decision shouldBe "INVALID"
                }
            }

            When("require 로 자기 팀 허용 리소스를 판정하면") {
                Then("예외 없이 끝난다") {
                    authorize.require(AuthorizeQuery(dev, "deploy:Read", "trn:telos:alpha:team-a:app/web", "r1"))
                }
            }

            When("require 로 다른 팀 리소스를 판정하면") {
                Then("ResourceNotFoundException(404) 이고 판정은 기록된다") {
                    shouldThrow<ResourceNotFoundException> {
                        authorize.require(AuthorizeQuery(dev, "deploy:Read", "trn:telos:alpha:team-b:app/web", "r2"))
                    }
                    verify { audit.record(match { it.requestId == "r2" && it.decision == "OTHER_TEAM" }) }
                }
            }

            When("require 로 자기 팀 리소스의 허용 없는 액션을 판정하면") {
                Then("ForbiddenResourceException(403) 이다") {
                    shouldThrow<ForbiddenResourceException> {
                        authorize.require(AuthorizeQuery(dev, "deploy:Rollback", "trn:telos:prod:team-a:app/web", "r3"))
                    }
                }
            }

            When("감사 기록이 실패해도") {
                every { audit.record(any()) } throws IllegalStateException("db down")
                val d = authorize.authorize(AuthorizeQuery(dev, "deploy:Read", "trn:telos:alpha:team-a:app/web", "t4"))
                Then("판정은 바뀌지 않는다") { d.reason shouldBe DecisionReason.ALLOW }
            }
        }

        Given("정책을 한 번도 읽지 못했다") {
            val source = mockk<PolicySourceOutPort> { every { read() } throws InvalidPolicyException("정책 디렉토리가 없다") }
            val audit = mockk<AuditOutPort>(relaxed = true)
            val authorize = useCase(source, audit)
            When("판정하면") {
                val d = authorize.authorize(AuthorizeQuery(dev, "deploy:Read", "trn:telos:alpha:team-a:app/web", "t5"))
                Then("NO_POLICY 로 거부하고(fail closed) 남긴다") {
                    d.reason shouldBe DecisionReason.NO_POLICY
                    verify { audit.record(match { it.decision == "NO_POLICY" && it.policyRevision == null }) }
                }
            }
            When("require 로 판정하면") {
                Then("ForbiddenResourceException(403) 이다") {
                    shouldThrow<ForbiddenResourceException> {
                        authorize.require(AuthorizeQuery(dev, "deploy:Read", "trn:telos:alpha:team-a:app/web", "t6"))
                    }
                }
            }
        }
    })
