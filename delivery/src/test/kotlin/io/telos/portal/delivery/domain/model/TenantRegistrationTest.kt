package io.telos.portal.delivery.domain.model

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import io.telos.portal.delivery.domain.exception.DeliveryErrorCode
import io.telos.portal.delivery.domain.exception.TenantRegistrationInvalidException
import org.junit.jupiter.api.Test

/** 팀 등록 입력 규칙 (telos-gitops schemas/tenant.schema.json, check-tenants.py 와 같다. ADR 0008, ADR 0032) */
class TenantRegistrationTest {
    private val small = QuotaPreset("small", BuildQuota("2", "2", "3Gi", "5Gi"))
    private val medium = QuotaPreset("medium", BuildQuota("4", "4", "6Gi", "10Gi"))

    private fun register(
        id: String? = "team-order",
        displayName: String? = "주문 팀",
        quotaPreset: String? = "small",
        targetClusters: List<String>? = listOf("alpha-kr1"),
        gitopsRepository: Boolean? = true,
        teamAdmins: List<String>? = listOf("kim"),
        reason: String? = "주문 서비스 이관",
    ) = TenantRegistration.of(
        id,
        displayName,
        quotaPreset,
        targetClusters,
        gitopsRepository,
        teamAdmins,
        reason,
        listOf(small, medium),
        listOf(EnvironmentId("alpha-kr1")),
        "alanhakhyeonsong",
    )

    private fun violations(block: () -> Unit) = shouldThrow<TenantRegistrationInvalidException>(block).violations

    @Test
    fun `정상 입력은 프리셋을 펼치고 저장소 이름을 telos-gitops-id 로 고정한다`() {
        val r = register()
        r.tenant shouldBe TenantId("team-order")
        r.quotaPreset shouldBe small
        r.targetClusters shouldBe listOf(EnvironmentId("alpha-kr1"))
        r.gitopsRepository shouldBe GitRepository("alanhakhyeonsong", "telos-gitops-team-order")
        r.teamAdmins shouldBe listOf("kim")
        register(gitopsRepository = false).gitopsRepository.shouldBeNull()
        // 대상 클러스터를 비우면 deploy 를 쓰지 않는다(프로필 기본값)
        register(targetClusters = null).targetClusters shouldBe emptyList()
    }

    @Test
    fun `팀 ID 길이 경계는 42자다 (빌드 네임스페이스 차트 제한)`() {
        register(id = "a".repeat(42)).tenant.value.length shouldBe 42
        violations { register(id = "a".repeat(43)) }.single().field shouldBe "id"
        register(id = "a").tenant.value shouldBe "a"
    }

    @Test
    fun `팀 ID 는 소문자로 시작하고 영숫자로 끝나는 RFC 1123 라벨이다`() {
        listOf("", "1team", "Team", "team_a", "-team", "team-", "팀", "team.a").forEach { bad ->
            violations { register(id = bad) }.map { it.field } shouldBe listOf("id")
        }
        violations { register(id = null) }.single().field shouldBe "id"
    }

    @Test
    fun `입력 위반은 모두 모아 필드별로 준다`() {
        val e =
            shouldThrow<TenantRegistrationInvalidException> {
                register(
                    id = "Bad",
                    displayName = " ",
                    quotaPreset = "huge",
                    targetClusters = listOf("mgmt-kr1", "nope"),
                    gitopsRepository = null,
                    teamAdmins = listOf("Kim", "ok", "ok"),
                    reason = "a".repeat(501),
                )
            }
        e.code shouldBe DeliveryErrorCode.VALIDATION_FAILED
        e.violations.map { it.field } shouldContainExactlyInAnyOrder
            listOf(
                "id",
                "displayName",
                "quotaPreset",
                "targetClusters[0]",
                "targetClusters[1]",
                "gitopsRepository",
                "teamAdmins[0]",
                "teamAdmins",
                "reason",
            )
    }

    @Test
    fun `표시 이름은 1~64자 한 줄이다`() {
        register(displayName = "가".repeat(64)).displayName.length shouldBe 64
        violations { register(displayName = "가".repeat(65)) }.single().field shouldBe "displayName"
        violations { register(displayName = "a\nb") }.single().field shouldBe "displayName"
        violations { register(displayName = null) }.single().field shouldBe "displayName"
    }

    @Test
    fun `등록 사유는 필수이고 앞뒤 공백을 뺀 500자까지다`() {
        register(reason = "  주문 서비스 이관\n담당 kim  ").reason shouldBe "주문 서비스 이관\n담당 kim"
        register(reason = "a".repeat(500)).reason.length shouldBe 500
        listOf(null, "", "   ", "\n\t").forEach { blank ->
            violations { register(reason = blank) }.map { it.field } shouldBe listOf("reason")
        }
        violations { register(reason = "a".repeat(501)) }.single().field shouldBe "reason"
    }

    @Test
    fun `team-admin 은 1~5명이고 Keycloak 사용자 이름 형식이다`() {
        register(teamAdmins = listOf("a", "b.c", "d-e", "f_g", "h@example.com")).teamAdmins.size shouldBe 5
        violations { register(teamAdmins = emptyList()) }.single().field shouldBe "teamAdmins"
        violations { register(teamAdmins = listOf("a", "b", "c", "d", "e", "f")) }.single().field shouldBe "teamAdmins"
        violations { register(teamAdmins = listOf("kim, lee")) }.single().field shouldBe "teamAdmins[0]"
        violations { register(teamAdmins = listOf("{ kind: Group }")) }.single().field shouldBe "teamAdmins[0]"
    }

    @Test
    fun `배포 대상은 Management 가 아닌 대응표 클러스터만이고 중복은 안 된다`() {
        violations { register(targetClusters = listOf("mgmt-kr1")) }.single().field shouldBe "targetClusters[0]"
        violations { register(targetClusters = listOf("alpha-kr1", "alpha-kr1")) }.single().field shouldBe "targetClusters"
    }

    @Test
    fun `예약 ID 는 platform 과 telos- 접두사다`() {
        TenantIdRules.reserved("platform") shouldBe true
        TenantIdRules.reserved("telos-x") shouldBe true
        TenantIdRules.reserved("platforms") shouldBe false
        TenantIdRules.reserved("team-telos") shouldBe false
    }

    @Test
    fun `접두 충돌은 양방향이고 하이픈 경계에서만이다 (ADR 0008)`() {
        // 새 ID 가 기존 ID + '-' 로 시작
        TenantIdRules.prefixConflict("team-sample-x", listOf("platform", "team-sample")) shouldBe "team-sample"
        // 기존 ID 가 새 ID + '-' 로 시작
        TenantIdRules.prefixConflict("team", listOf("platform", "team-sample")) shouldBe "team-sample"
        TenantIdRules.prefixConflict("teamsample", listOf("team")).shouldBeNull()
        TenantIdRules.prefixConflict("team-order", listOf("team-sample", "team-prove", "platform")).shouldBeNull()
        // 같은 ID 는 접두 충돌이 아니다(중복은 따로 409 TENANT_EXISTS)
        TenantIdRules.prefixConflict("team-a", listOf("team-a")).shouldBeNull()
        TenantIdRules.prefixConflict("platform-ops", listOf("platform")) shouldBe "platform"
    }

    @Test
    fun `쿼터는 스키마 형식이어야 한다(설정 오류는 기동 실패)`() {
        shouldThrow<IllegalArgumentException> { BuildQuota("0", "2", "3Gi", "5Gi") }
        shouldThrow<IllegalArgumentException> { BuildQuota("2", "2.5", "3Gi", "5Gi") }
        shouldThrow<IllegalArgumentException> { BuildQuota("2", "2", "3G", "5Gi") }
        BuildQuota("2", "500m", "512Mi", "1Gi").requestsCpu shouldBe "500m"
        listOf(small.name, medium.name) shouldContain "small"
    }
}
