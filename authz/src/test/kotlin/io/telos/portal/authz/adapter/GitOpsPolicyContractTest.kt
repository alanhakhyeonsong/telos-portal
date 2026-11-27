package io.telos.portal.authz.adapter

import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe
import io.telos.portal.authz.adapter.condition.celOut.CelConditionAdapter
import io.telos.portal.authz.adapter.policy.fileOut.FilePolicySourceAdapter
import io.telos.portal.authz.application.service.support.PolicyEvaluator
import io.telos.portal.authz.application.service.support.PolicyValidator
import io.telos.portal.authz.domain.model.Action
import io.telos.portal.authz.domain.model.DecisionReason
import io.telos.portal.authz.domain.model.PlatformRole
import io.telos.portal.authz.domain.model.Principal
import io.telos.portal.authz.domain.model.TenantId
import io.telos.portal.authz.domain.model.Trn
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths

/**
 * 실제 정책 원본(작업 공간 telos-gitops/iam)으로 판정을 확인한다 (ADR 0031, 계획 portal-observe-mgmt-delivery A2).
 * 저장소가 옆에 없으면(CI 빌드 Pod) 건너뛴다. 위치는 TELOS_GITOPS_DIR, 없으면 ../../telos-gitops
 */
class GitOpsPolicyContractTest {
    private val dir: Path =
        Paths
            .get(System.getenv("TELOS_GITOPS_DIR") ?: "../../telos-gitops")
            .resolve("iam")
            .toAbsolutePath()
            .normalize()
    private val conditions = CelConditionAdapter()

    private fun reason(
        p: Principal,
        action: String,
        resource: String,
    ): DecisionReason {
        assumeTrue(Files.isDirectory(dir), "telos-gitops/iam 이 없어 건너뛴다: $dir")
        val set = FilePolicySourceAdapter(dir).read()
        return PolicyEvaluator(conditions).evaluate(set, p, Action.parse(action), Trn.parse(resource)).reason
    }

    private val operator =
        Principal("sub-op", "op", listOf(TenantId("platform")), setOf(PlatformRole.OPERATOR), setOf("telos-operators", "tenant-platform"))
    private val developer = Principal("sub-dev", "sample-dev", listOf(TenantId("team-sample")), emptySet(), setOf("tenant-team-sample"))

    @Test
    fun `정책 원본이 적재 규칙(어휘 포함)에 맞는다`() {
        assumeTrue(Files.isDirectory(dir), "telos-gitops/iam 이 없어 건너뛴다: $dir")
        PolicyValidator(conditions).errors(FilePolicySourceAdapter(dir).read()).shouldBeEmpty()
    }

    @Test
    fun `운영자는 platform 테넌트의 Management 앱을 롤백할 수 있다 (백로그 4_2)`() {
        reason(operator, "deploy:Rollback", "trn:telos:mgmt:platform:app/portal-web") shouldBe DecisionReason.ALLOW
    }

    @Test
    fun `개발자는 논리 환경 alpha 의 자기 앱을 롤백할 수 있고 Management 는 아니다`() {
        reason(developer, "deploy:Rollback", "trn:telos:alpha:team-sample:app/sample-app") shouldBe DecisionReason.ALLOW
        reason(developer, "deploy:Rollback", "trn:telos:mgmt:team-sample:app/sample-app") shouldBe DecisionReason.NO_MATCHING_POLICY
    }

    @Test
    fun `운영자는 팀 등록(platform RegisterTenant)을 할 수 있고 팀 개발자는 아니다 (ADR 0032, iam 변경 없이 platform 와일드카드)`() {
        reason(operator, "platform:RegisterTenant", "trn:telos:mgmt:*:platform/tenants") shouldBe DecisionReason.ALLOW
        reason(developer, "platform:RegisterTenant", "trn:telos:mgmt:*:platform/tenants") shouldBe DecisionReason.NO_MATCHING_POLICY
    }
}
