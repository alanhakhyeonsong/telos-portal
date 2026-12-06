package io.telos.portal.delivery.application

import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import io.telos.portal.delivery.application.port.outbound.cd.AppSyncState
import io.telos.portal.delivery.application.port.outbound.cd.SyncStateOutPort
import io.telos.portal.delivery.application.port.outbound.ci.CiBuild
import io.telos.portal.delivery.application.port.outbound.scm.DeployedImage
import io.telos.portal.delivery.application.service.PollDeliveriesUseCase
import io.telos.portal.delivery.application.service.support.DeliveryReconciler
import io.telos.portal.delivery.application.service.support.DeliveryRecorder
import io.telos.portal.delivery.application.service.support.DeployEnvPolicy
import io.telos.portal.delivery.application.service.support.PollSettings
import io.telos.portal.delivery.application.service.support.RollbackPlanner
import io.telos.portal.delivery.domain.model.BuildStarted
import io.telos.portal.delivery.domain.model.CommitSha
import io.telos.portal.delivery.domain.model.DeliveryFixtures
import io.telos.portal.delivery.domain.model.DeliveryFixtures.SCOPE
import io.telos.portal.delivery.domain.model.DeliveryKey
import io.telos.portal.delivery.domain.model.DeliveryRecord
import io.telos.portal.delivery.domain.model.DeliveryStatus
import io.telos.portal.delivery.domain.model.EnvironmentId
import io.telos.portal.delivery.domain.model.GitRepository
import io.telos.portal.delivery.domain.model.HealthStatus
import io.telos.portal.delivery.domain.model.SyncStatus
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.UUID

/**
 * 같은 커밋 재빌드와 점진 배포 정지·중단 (계획 portal-progressive-delivery-fixes I1·I2, FX-D1).
 * 2026-12-06 화면 검증 재현: 커밋 f515baa 빌드 #16 배포 뒤 #17 을 블루그린으로 올리고 중단했더니 기록 하나가 DEPLOYED 로 남고
 * 롤백 기본 대상이 다른 커밋(7812150)이었다. 기록이 빌드 단위면 #17 은 따로 DEGRADED 이고 기본 대상은 #16 이다
 */
class RebuildDeliveryTest :
    BehaviorSpec({
        val repo = GitRepository("o", "telos-gitops-team-a")
        val sha = CommitSha("f".repeat(40))
        val previous = CommitSha("7".repeat(40))

        /** 조회 하나의 도구 상태: 최근 빌드, 동기화된 값 파일의 빌드 번호, 앱 건강 */
        class World {
            var builds: List<CiBuild> = emptyList()
            var image: DeployedImage? = null
            var health: HealthStatus = HealthStatus.HEALTHY
            var revision = CommitSha("9".repeat(40))

            /** 동기화 관찰 시각. 조회마다 늘어난다(실제 Argo CD 관찰처럼) */
            var observed = 30L
        }

        fun buildId(n: Long) = "jenkins-team-a-web-main-$n"

        fun poll(
            world: World,
            records: MemoryRecords,
        ): PollDeliveriesUseCase {
            val cd =
                mockk<SyncStateOutPort> {
                    every { applications() } answers {
                        listOf(
                            AppSyncState(
                                SCOPE,
                                repo,
                                world.revision,
                                SyncStatus.SYNCED,
                                world.health,
                                false,
                                DeliveryFixtures.at(world.observed++),
                            ),
                        )
                    }
                }
            var t = DeliveryFixtures.at(40)
            val clock =
                object : Clock() {
                    override fun getZone() = ZoneOffset.UTC

                    override fun withZone(zone: ZoneId?) = this

                    override fun instant(): Instant = t.also { t = t.plusSeconds(1) }
                }
            val settings = PollSettings(EnvironmentId("alpha"))
            val reconciler =
                DeliveryReconciler(
                    FakeBuilds { world.builds },
                    FakeImages { if (it == SCOPE) world.image else null },
                    records,
                    DeliveryRecorder(records, clock),
                    settings,
                    DeployEnvPolicy(settings),
                )
            return PollDeliveriesUseCase(cd, reconciler)
        }

        Given("빌드 #16 이 배포돼 있고 같은 커밋을 다시 빌드한 #17 이 GitOps 에 반영됐다") {
            val records = MemoryRecords()
            val world = World()
            val poll = poll(world, records)
            world.builds = listOf(PollFixtures.build(16, sha))
            world.image = DeployedImage(sha, null, buildId(16))
            poll.poll()
            world.builds = listOf(PollFixtures.build(17, sha), PollFixtures.build(16, sha))
            world.image = DeployedImage(sha, null, buildId(17))
            world.revision = CommitSha("8".repeat(40))

            When("점진 배포가 정지해 있으면 (Argo CD 건강 Suspended)") {
                world.health = HealthStatus.SUSPENDED
                poll.poll()
                Then("#17 은 따로 GITOPS_APPLIED 이고 #16 은 DEPLOYED 로 남는다") {
                    records.status(sha, 17) shouldBe DeliveryStatus.GITOPS_APPLIED
                    records.status(sha, 16) shouldBe DeliveryStatus.DEPLOYED
                }
                Then("롤백 기본 대상은 지금 배포(#16)다 (Git 이 앞섬)") {
                    val target = RollbackPlanner().target(records.list(SCOPE, 50, null), null)
                    target.key shouldBe DeliveryKey(SCOPE, sha, 16)
                }
            }

            When("중단하면 (Argo CD 건강 Degraded)") {
                world.health = HealthStatus.DEGRADED
                poll.poll()
                Then("#17 은 DEGRADED, #16 은 DEPLOYED 이고 기본 대상은 #16 이다") {
                    records.status(sha, 17) shouldBe DeliveryStatus.DEGRADED
                    records.status(sha, 16) shouldBe DeliveryStatus.DEPLOYED
                    RollbackPlanner().target(records.list(SCOPE, 50, null), null).key.buildNumber shouldBe 16
                }
                Then("한 번 더 조회해도 바뀌는 것이 없다 (멱등)") {
                    poll.poll().changed shouldBe 0
                }
            }

            When("끝까지 진행하면 (Healthy)") {
                world.health = HealthStatus.HEALTHY
                poll.poll()
                Then("#17 이 DEPLOYED 이고 롤백 기본 대상은 바로 앞 빌드 #16 이다") {
                    records.status(sha, 17) shouldBe DeliveryStatus.DEPLOYED
                    RollbackPlanner().target(records.list(SCOPE, 50, null), null).key.buildNumber shouldBe 16
                }
            }
        }

        Given("같은 커밋의 #17 이 배포됐는데 #16 의 GitOps 반영 기록은 동기화를 보지 못했다") {
            val records = MemoryRecords()
            val world = World()
            val poll = poll(world, records)
            world.builds = listOf(PollFixtures.build(17, sha), PollFixtures.build(16, sha))
            world.image = DeployedImage(sha, null, buildId(17))

            When("조회하면") {
                poll.poll()
                Then("#16 은 SUPERSEDED 로 끝난다 (재빌드가 앞 빌드를 밀어냄)") {
                    records.status(sha, 17) shouldBe DeliveryStatus.DEPLOYED
                    records.status(sha, 16) shouldBe DeliveryStatus.SUPERSEDED
                }
            }
        }

        Given("빌드 단위 이전에 커밋 하나로 합쳐진 기록이 마지막 빌드 #5 로 남아 있다") {
            val records = MemoryRecords()
            val merged =
                DeliveryRecord
                    .open(
                        UUID.randomUUID(),
                        DeliveryKey(SCOPE, previous, 5),
                        BuildStarted(5, DeliveryFixtures.at(0)),
                        DeliveryFixtures.at(0),
                    )!!
            records.insert(merged)
            val world = World()
            world.builds = listOf(PollFixtures.build(5, previous), PollFixtures.build(3, previous))
            world.image = DeployedImage(previous, null, buildId(5))
            val poll = poll(world, records)

            When("조회 창에 같은 커밋의 앞 빌드 #3 이 보이면") {
                poll.poll()
                Then("#3 의 기록을 새로 열지 않는다 (과거 기록은 고치지 않는다)") {
                    records.status(previous, 3) shouldBe null
                    records.status(previous, 5) shouldBe DeliveryStatus.DEPLOYED
                    records.size() shouldBe 1
                }
            }
        }

        Given("합쳐진 과거 기록이 마지막 빌드 #7 로 남았는데 값 파일은 앞 빌드 #5 를 가리킨다 (빌드 단위 이전 재빌드)") {
            val records = MemoryRecords()
            records.insert(
                DeliveryRecord
                    .open(
                        UUID.randomUUID(),
                        DeliveryKey(SCOPE, previous, 7),
                        BuildStarted(7, DeliveryFixtures.at(0)),
                        DeliveryFixtures.at(0),
                    )!!,
            )
            val world = World()
            world.image = DeployedImage(previous, null, buildId(5))
            val poll = poll(world, records)

            When("조회하면") {
                poll.poll()
                Then("#5 기록을 새로 열지 않고, 동기화는 그 커밋의 합쳐진 기록에 반영한다 (버리지 않는다)") {
                    records.status(previous, 5) shouldBe null
                    records.status(previous, 7) shouldBe DeliveryStatus.DEPLOYED
                    records.size() shouldBe 1
                }
            }
        }

        Given("값 파일의 빌드 ID 를 읽지 못한다 (손으로 고친 값 파일)") {
            val records = MemoryRecords()
            val world = World()
            world.builds = listOf(PollFixtures.build(17, sha), PollFixtures.build(16, sha))
            world.image = DeployedImage(sha, null, "manual")
            val poll = poll(world, records)

            When("조회하면") {
                poll.poll()
                Then("그 커밋의 가장 새 빌드 기록에 동기화를 반영한다") {
                    records.status(sha, 17) shouldBe DeliveryStatus.DEPLOYED
                    records.status(sha, 16) shouldBe DeliveryStatus.SUPERSEDED
                }
            }
        }
    })
