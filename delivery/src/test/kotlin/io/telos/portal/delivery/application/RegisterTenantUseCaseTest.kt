package io.telos.portal.delivery.application

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldNotContain
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.telos.portal.delivery.application.CatalogFakes.FakeCatalog
import io.telos.portal.delivery.application.port.inbound.platform.PullRequestState
import io.telos.portal.delivery.application.port.inbound.platform.RegisterTenantCommand
import io.telos.portal.delivery.application.port.outbound.catalog.CatalogTenant
import io.telos.portal.delivery.application.service.RegisterTenantUseCase
import io.telos.portal.delivery.domain.exception.CatalogWriteUnavailableException
import io.telos.portal.delivery.domain.exception.RegistrationInProgressException
import io.telos.portal.delivery.domain.exception.ScmApiFailedException
import io.telos.portal.delivery.domain.exception.TenantExistsException
import io.telos.portal.delivery.domain.exception.TenantIdConflictException
import io.telos.portal.delivery.domain.exception.TenantIdReservedException
import io.telos.portal.delivery.domain.exception.TenantRegistrationInvalidException
import io.telos.portal.delivery.domain.model.EnvironmentId
import io.telos.portal.delivery.domain.model.TenantId

/** 팀 등록 요청: 입력 검사 → 예약 → 카탈로그 쓰기 가능 → 중복·진행 중·접두 충돌 → PR (ADR 0032). 카탈로그 포트는 가짜 */
class RegisterTenantUseCaseTest :
    BehaviorSpec({
        fun command(
            id: String? = "team-order",
            teamAdmins: List<String>? = listOf("kim"),
        ) = RegisterTenantCommand(
            id = id,
            displayName = "주문 팀",
            quotaPreset = "small",
            targetClusters = listOf("alpha-kr1"),
            gitopsRepository = true,
            teamAdmins = teamAdmins,
            reason = "주문 서비스 이관",
            requestedBy = "op",
            requestId = "trace-1",
        )

        fun catalog() =
            FakeCatalog().apply {
                files["platform"] = CatalogTenant(TenantId("platform"), null, listOf("mgmt", "mgmt-kr1"))
                files["team-sample"] = CatalogTenant(TenantId("team-sample"), null, null)
            }

        Given("빈 자리의 새 팀") {
            val catalog = catalog()
            val useCase = RegisterTenantUseCase(catalog, CatalogFakes.settings)
            When("등록을 요청하면") {
                val receipt = useCase.register(command())
                Then("등록 브랜치에 두 파일을 담은 PR 하나를 열고 번호·주소를 준다") {
                    receipt.tenant shouldBe TenantId("team-order")
                    receipt.pullRequest.number shouldBe 12
                    receipt.pullRequest.state shouldBe PullRequestState.OPEN
                    val (branch, files, text) = catalog.proposed.single()
                    branch shouldBe "portal/register-tenant-team-order"
                    files.keys shouldBe setOf("tenants/team-order.yaml", "iam/bindings/team-order.yaml")
                    text.first shouldBe "feat(tenants): team-order 등록 (포털)"
                    text.second shouldContain "요청자: op"
                    text.second shouldContain "주문 서비스 이관"
                    catalog.deleted shouldBe listOf("portal/register-tenant-team-order")
                }
            }
        }

        Given("폼 선택지") {
            Then("ID 상한 42, 설정의 프리셋과 대상 클러스터다") {
                val options = RegisterTenantUseCase(catalog(), CatalogFakes.settings).options()
                options.idMaxLength shouldBe 42
                options.quotaPresets.map { it.name } shouldBe listOf("small", "medium")
                options.targetClusters shouldBe listOf(EnvironmentId("alpha-kr1"))
            }
        }

        Given("규칙에 맞지 않는 입력") {
            val catalog = catalog()
            val useCase = RegisterTenantUseCase(catalog, CatalogFakes.settings)
            Then("필드별 400 이고 카탈로그를 읽지 않는다") {
                val e =
                    shouldThrow<TenantRegistrationInvalidException> {
                        useCase.register(
                            command(id = "a".repeat(43), teamAdmins = emptyList()),
                        )
                    }
                e.violations.map { it.field } shouldBe listOf("id", "teamAdmins")
                catalog.calls.shouldBeEmpty()
            }
        }

        Given("예약 ID") {
            val catalog = catalog()
            val useCase = RegisterTenantUseCase(catalog, CatalogFakes.settings)
            Then("platform 과 telos- 접두사는 409 TENANT_ID_RESERVED 이고 GitHub 를 부르지 않는다") {
                shouldThrow<TenantIdReservedException> { useCase.register(command(id = "platform")) }
                shouldThrow<TenantIdReservedException> { useCase.register(command(id = "telos-ops")) }
                catalog.calls.shouldBeEmpty()
            }
        }

        Given("포털 App 이 카탈로그 저장소에 없음") {
            val catalog = catalog().apply { installed = false }
            Then("503 CATALOG_WRITE_UNAVAILABLE") {
                shouldThrow<CatalogWriteUnavailableException> { RegisterTenantUseCase(catalog, CatalogFakes.settings).register(command()) }
                catalog.proposed.shouldBeEmpty()
            }
        }

        Given("이미 있는 팀") {
            Then("테넌트 파일이 있으면 409 TENANT_EXISTS") {
                shouldThrow<TenantExistsException> {
                    RegisterTenantUseCase(
                        catalog(),
                        CatalogFakes.settings,
                    ).register(command(id = "team-sample"))
                }
            }
            Then("바인딩 파일만 있어도 409 TENANT_EXISTS (덮어쓰지 않는다)") {
                val catalog = catalog().apply { bindingsOnly += "team-order" }
                shouldThrow<TenantExistsException> { RegisterTenantUseCase(catalog, CatalogFakes.settings).register(command()) }
            }
        }

        Given("같은 ID 의 등록 PR 이 열려 있음") {
            val catalog = catalog().apply { proposals += CatalogFakes.pr("team-order", 7) }
            Then("409 REGISTRATION_IN_PROGRESS 와 PR 주소") {
                val e =
                    shouldThrow<RegistrationInProgressException> {
                        RegisterTenantUseCase(
                            catalog,
                            CatalogFakes.settings,
                        ).register(command())
                    }
                e.pullRequestUrl shouldBe "https://github.com/alanhakhyeonsong/telos-gitops/pull/7"
                catalog.proposed.shouldBeEmpty()
            }
        }

        Given("접두 충돌") {
            Then("새 ID 가 카탈로그 ID + '-' 로 시작하면 409 TENANT_ID_CONFLICT") {
                val e =
                    shouldThrow<TenantIdConflictException> {
                        RegisterTenantUseCase(catalog(), CatalogFakes.settings).register(command(id = "team-sample-two"))
                    }
                e.conflictingTenant shouldBe "team-sample"
            }
            Then("카탈로그 ID 가 새 ID + '-' 로 시작해도 충돌이다") {
                val e =
                    shouldThrow<TenantIdConflictException> {
                        RegisterTenantUseCase(
                            catalog(),
                            CatalogFakes.settings,
                        ).register(command(id = "team"))
                    }
                e.conflictingTenant shouldBe "team-sample"
            }
            Then("열린 등록 PR 의 ID 와도 양방향으로 본다") {
                val catalog = catalog().apply { proposals += CatalogFakes.pr("billing", 8) }
                shouldThrow<TenantIdConflictException> {
                    RegisterTenantUseCase(
                        catalog,
                        CatalogFakes.settings,
                    ).register(command(id = "billing-ops"))
                }.conflictingTenant shouldBe "billing"
                val other = catalog().apply { proposals += CatalogFakes.pr("pay-ops", 9) }
                shouldThrow<TenantIdConflictException> { RegisterTenantUseCase(other, CatalogFakes.settings).register(command(id = "pay")) }
                    .conflictingTenant shouldBe "pay-ops"
            }
            Then("닫힌 PR 의 ID 는 충돌로 보지 않는다") {
                val catalog = catalog().apply { proposals += CatalogFakes.pr("pay-ops", 9, open = false) }
                RegisterTenantUseCase(catalog, CatalogFakes.settings).register(command(id = "pay")).tenant shouldBe TenantId("pay")
            }
        }

        Given("GitHub 호출 실패") {
            Then("PR 생성 실패는 502 SCM_API_FAILED 다(브랜치 정리는 어댑터가 한다)") {
                val catalog = catalog().apply { proposeFailure = 500 }
                val e = shouldThrow<ScmApiFailedException> { RegisterTenantUseCase(catalog, CatalogFakes.settings).register(command()) }
                e.message!! shouldContain "HTTP 500"
            }
            Then("읽기 실패도 502 이고 PR 을 만들지 않는다") {
                val catalog = catalog().apply { failure = 503 }
                shouldThrow<ScmApiFailedException> { RegisterTenantUseCase(catalog, CatalogFakes.settings).register(command()) }
                catalog.calls shouldNotContain "propose"
            }
        }
    })
