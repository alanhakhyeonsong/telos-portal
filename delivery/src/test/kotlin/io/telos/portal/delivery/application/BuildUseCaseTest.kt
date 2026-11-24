package io.telos.portal.delivery.application

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.shouldBe
import io.telos.portal.common.http.ToolApiException
import io.telos.portal.delivery.application.port.inbound.app.AppKey
import io.telos.portal.delivery.application.port.inbound.build.QueueState
import io.telos.portal.delivery.application.port.inbound.build.QueueStatusResult
import io.telos.portal.delivery.application.port.outbound.ci.CiControlOutPort
import io.telos.portal.delivery.application.port.outbound.ci.CiLogChunk
import io.telos.portal.delivery.application.port.outbound.ci.CiQueueState
import io.telos.portal.delivery.application.service.BuildUseCase
import io.telos.portal.delivery.domain.exception.BuildNotFoundException
import io.telos.portal.delivery.domain.exception.ToolApiFailedException
import io.telos.portal.delivery.domain.model.AppName
import io.telos.portal.delivery.domain.model.CommitSha
import io.telos.portal.delivery.domain.model.TenantId

/** 빌드 실행·중단·조회. OutPort 는 가짜(value class 인자), 도구 실패는 역할 이름 ci-engine 으로 바뀐다 */
class BuildUseCaseTest :
    BehaviorSpec({
        val app = AppKey(TenantId("team-a"), AppName("web"))
        val missing = AppKey(TenantId("team-a"), AppName("nope"))
        val broken = AppKey(TenantId("team-a"), AppName("broken"))

        val control =
            object : CiControlOutPort {
                override fun run(
                    tenant: TenantId,
                    app: AppName,
                ): Long? =
                    when (app.value) {
                        "web" -> 82
                        "broken" -> throw ToolApiException("POST", "/job/team-a/job/broken/job/main/buildWithParameters", 503)
                        else -> null
                    }

                override fun queue(
                    tenant: TenantId,
                    app: AppName,
                    queueId: Long,
                ): CiQueueState? =
                    when (queueId) {
                        1L -> CiQueueState(false, null)
                        2L -> CiQueueState(false, 9)
                        3L -> CiQueueState(true, null)
                        else -> null
                    }

                override fun cancel(
                    tenant: TenantId,
                    app: AppName,
                    number: Long,
                ) = number == 9L

                override fun log(
                    tenant: TenantId,
                    app: AppName,
                    number: Long,
                    start: Long,
                ): CiLogChunk? = if (number == 9L) CiLogChunk("hello", start + 5, false) else null
            }
        val builds = FakeBuilds { listOf(PollFixtures.build(2, CommitSha("1".repeat(40)), result = null)) }
        val useCase = BuildUseCase(builds, control)

        Given("앱 Job 이 있다") {
            When("실행하면") {
                Then("큐 항목 ID 를 준다") { useCase.run(app) shouldBe 82 }
            }
            When("큐 상태를 보면") {
                Then("대기, 시작(빌드 번호), 취소로 나눈다") {
                    useCase.queue(app, 1) shouldBe QueueStatusResult(QueueState.WAITING, null)
                    useCase.queue(app, 2) shouldBe QueueStatusResult(QueueState.STARTED, 9)
                    useCase.queue(app, 3) shouldBe QueueStatusResult(QueueState.CANCELLED, null)
                    shouldThrow<BuildNotFoundException> { useCase.queue(app, 4) }
                }
            }
            When("중단·로그·목록을 부르면") {
                Then("있는 빌드는 처리하고 없는 빌드는 BuildNotFoundException") {
                    useCase.cancel(app, 9)
                    shouldThrow<BuildNotFoundException> { useCase.cancel(app, 10) }
                    useCase.log(app, 9, 0).next shouldBe 5
                    shouldThrow<BuildNotFoundException> { useCase.log(app, 10, 0) }
                    useCase.recent(app, 20).single().result shouldBe null
                }
            }
        }

        Given("Job 이 없거나 도구가 실패한다") {
            When("실행하면") {
                Then("Job 없음은 BuildNotFoundException, 도구 실패는 역할 이름과 상태만 담은 ToolApiFailedException") {
                    shouldThrow<BuildNotFoundException> { useCase.run(missing) }
                    val e = shouldThrow<ToolApiFailedException> { useCase.run(broken) }
                    e.message shouldBe "ci-engine 호출에 실패했습니다 (HTTP 503)"
                }
            }
        }
    })
