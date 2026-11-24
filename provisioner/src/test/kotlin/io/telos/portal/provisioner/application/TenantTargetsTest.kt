package io.telos.portal.provisioner.application

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.telos.portal.provisioner.application.service.support.ProvisionerSettings
import io.telos.portal.provisioner.domain.exception.CatalogInvalidException
import io.telos.portal.provisioner.domain.model.TenantId
import io.telos.portal.provisioner.domain.model.TenantSpec
import org.junit.jupiter.api.Test

/** 테넌트별 배포 대상 클러스터 (5-5 P7, D4): 기본은 프로필 값, Management 는 플랫폼 테넌트만 */
class TenantTargetsTest {
    private val settings =
        ProvisionerSettings(
            profile = "local",
            managementCluster = "mgmt",
            targetClusters = listOf("alpha"),
            deployEnvCluster = "alpha",
            registryHost = "harbor.telos.internal",
            caCertificate = "CA",
            knownHosts = "github.com ssh-ed25519 X\n",
            branchProtectionRequired = false,
        )

    private fun tenant(
        id: String,
        targets: List<String>?,
    ) = TenantSpec(TenantId(id), "git@github.com:o/g.git", targets)

    @Test
    fun `값이 없으면 프로필 대상 클러스터와 배포 환경이다`() {
        settings.targetsOf(tenant("team-a", null)) shouldBe listOf("alpha")
        settings.deployEnvOf(tenant("team-a", null)) shouldBe "alpha"
    }

    @Test
    fun `플랫폼 테넌트는 Management 에 배포하고 첫 항목이 자동 배포 환경이다`() {
        settings.targetsOf(tenant("platform", listOf("mgmt"))) shouldBe listOf("mgmt")
        settings.deployEnvOf(tenant("platform", listOf("mgmt", "alpha"))) shouldBe "mgmt"
    }

    @Test
    fun `사용자 테넌트의 Management, 알 수 없는 클러스터, 빈 목록, 중복은 원본 오류다`() {
        listOf(
            tenant("team-a", listOf("mgmt")) to "플랫폼 테넌트만",
            tenant("team-a", listOf("prod")) to "알 수 없는 클러스터",
            tenant("team-a", emptyList()) to "비어 있다",
            tenant("team-a", listOf("alpha", "alpha")) to "두 번",
        ).forEach { (t, why) ->
            shouldThrow<CatalogInvalidException> { settings.targetsOf(t) }.message!! shouldContain why
        }
    }

    @Test
    fun `Management 에는 테넌트 오브젝트를 만들지 않는다`() {
        val platform = tenant("platform", listOf("mgmt", "alpha"))
        settings.tenantObjectTargetsOf(platform) shouldBe listOf("alpha")
        settings.tenantObjectTargetsOf(tenant("platform", listOf("mgmt"))) shouldBe emptyList()
    }
}
