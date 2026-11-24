package io.telos.portal.provisioner.application

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.telos.portal.provisioner.application.service.support.ProvisionerSettings
import io.telos.portal.provisioner.domain.exception.CatalogInvalidException
import io.telos.portal.provisioner.domain.model.AppName
import io.telos.portal.provisioner.domain.model.AppSpec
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
    fun `사용자 테넌트의 Management, 아는 클러스터가 없는 목록, 빈 목록, 중복은 원본 오류다`() {
        listOf(
            tenant("team-a", listOf("mgmt")) to "플랫폼 테넌트만",
            tenant("team-a", listOf("prod")) to "아는 클러스터가 없다",
            tenant("team-a", listOf("alpha-kr1")) to "아는 클러스터가 없다",
            tenant("team-a", emptyList()) to "비어 있다",
            tenant("team-a", listOf("alpha", "alpha")) to "두 번",
        ).forEach { (t, why) ->
            shouldThrow<CatalogInvalidException> { settings.targetsOf(t) }.message!! shouldContain why
        }
    }

    @Test
    fun `다른 프로필 클러스터 id 는 무시하고 이 프로필이 아는 것만 남긴다 (N6 계약 D1)`() {
        settings.targetsOf(tenant("team-a", listOf("alpha", "alpha-kr1"))) shouldBe listOf("alpha")
        settings.deployEnvOf(tenant("team-a", listOf("alpha-kr1", "alpha"))) shouldBe "alpha"
        settings.targetsOf(tenant("platform", listOf("mgmt", "mgmt-kr1"))) shouldBe listOf("mgmt")

        val nhncloud = settings.copy(profile = "nhncloud", managementCluster = "mgmt-kr1", targetClusters = listOf("alpha-kr1"))
        nhncloud.targetsOf(tenant("team-a", listOf("alpha", "alpha-kr1"))) shouldBe listOf("alpha-kr1")
        nhncloud.deployEnvOf(tenant("team-a", listOf("alpha", "alpha-kr1"))) shouldBe "alpha-kr1"
        nhncloud.tenantObjectTargetsOf(tenant("platform", listOf("mgmt", "mgmt-kr1"))) shouldBe emptyList()
        nhncloud.targetsOf(tenant("team-a", null)) shouldBe listOf("alpha-kr1")
        shouldThrow<CatalogInvalidException> { nhncloud.targetsOf(tenant("team-a", listOf("alpha"))) }.message!! shouldContain
            "이 프로필(nhncloud)이 아는 클러스터가 없다"
    }

    private fun app(clusters: List<String>) = AppSpec(TenantId("team-a"), AppName("web"), listOf("team-a"), clusters, null)

    @Test
    fun `앱 네임스페이스 대상은 아는 클러스터만, Management 는 빼고, 아는 것이 없으면 원본 오류다`() {
        settings.appNamespaceTargetsOf(app(listOf("alpha", "alpha-kr1"))) shouldBe listOf("alpha")
        settings.appNamespaceTargetsOf(app(listOf("mgmt", "mgmt-kr1"))) shouldBe emptyList()
        settings.appNamespaceTargetsOf(app(emptyList())) shouldBe emptyList()
        shouldThrow<CatalogInvalidException> { settings.appNamespaceTargetsOf(app(listOf("alpha-kr1"))) }.message!! shouldContain
            "apps/web/app.yaml"
    }

    @Test
    fun `Management 에는 테넌트 오브젝트를 만들지 않는다`() {
        val platform = tenant("platform", listOf("mgmt", "alpha"))
        settings.tenantObjectTargetsOf(platform) shouldBe listOf("alpha")
        settings.tenantObjectTargetsOf(tenant("platform", listOf("mgmt"))) shouldBe emptyList()
    }
}
