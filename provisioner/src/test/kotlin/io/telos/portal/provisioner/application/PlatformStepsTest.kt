package io.telos.portal.provisioner.application

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import io.telos.portal.provisioner.application.port.outbound.cluster.ApplyOutcome
import io.telos.portal.provisioner.application.port.outbound.cluster.ClusterOutPort
import io.telos.portal.provisioner.application.port.outbound.cluster.ResourceRef
import io.telos.portal.provisioner.application.port.outbound.identity.IdentityOutPort
import io.telos.portal.provisioner.application.port.outbound.identity.TeamGroup
import io.telos.portal.provisioner.application.port.outbound.scm.ScmRepository
import io.telos.portal.provisioner.application.port.outbound.secrets.SecretsOutPort
import io.telos.portal.provisioner.application.service.step.CiPipelineStep
import io.telos.portal.provisioner.application.service.step.IdentityStep
import io.telos.portal.provisioner.application.service.step.TargetClusterStep
import io.telos.portal.provisioner.application.service.support.ProvisionerSettings
import io.telos.portal.provisioner.domain.exception.ProvisionerErrorCode
import io.telos.portal.provisioner.domain.exception.ReconcileStepException
import io.telos.portal.provisioner.domain.model.AppName
import io.telos.portal.provisioner.domain.model.AppSpec
import io.telos.portal.provisioner.domain.model.ReconcileOutcome
import io.telos.portal.provisioner.domain.model.TenantId
import io.telos.portal.provisioner.domain.model.TenantSpec
import org.junit.jupiter.api.Test

class PlatformStepsTest {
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
    private val tenant = TenantSpec(TenantId("team-a"), "git@github.com:o/telos-gitops-team-a.git")

    private fun kinds(applied: List<Map<String, Any?>>) = applied.map { it["kind"] }

    @Test
    fun `대상 클러스터 - 스토어·pull 자격 증명·검증 정책 둘·인증서·Gateway 리스너`() {
        val cluster = mockk<ClusterOutPort>()
        val secrets = mockk<SecretsOutPort>()
        val applied = mutableListOf<Map<String, Any?>>()
        every { secrets.signingPublicKey("cosign-team-a") } returns "PEM"
        val owners = mutableListOf<String?>()
        every { cluster.apply("alpha", capture(applied), false, captureNullable(owners)) } returns ApplyOutcome.UNCHANGED
        TargetClusterStep(cluster, secrets, settings).run(tenant, false).outcome shouldBe ReconcileOutcome.UNCHANGED
        // 공유 Gateway 리스너만 테넌트별 필드 관리자 (같은 관리자로 다른 리스너를 보내면 앞 리스너가 지워진다)
        owners shouldBe listOf(null, null, null, null, null, "tenant-team-a")
        kinds(applied) shouldBe
            listOf("ClusterSecretStore", "ExternalSecret", "ImageValidatingPolicy", "ClusterPolicy", "Certificate", "Gateway")

        @Suppress("UNCHECKED_CAST")
        val store = applied[0]["spec"] as Map<String, Map<String, Map<String, Map<String, Any?>>>>
        store["provider"]!!["vault"]!!["auth"]!!["jwt"].toString() shouldContain "role=eso-team-a"
        store["provider"]!!["vault"]!!["server"] shouldBe "https://openbao.ops.telos.internal"

        // 공유 Gateway 에는 라벨을 붙이지 않고 자기 리스너 하나만 보낸다
        @Suppress("UNCHECKED_CAST")
        val gw = applied[5]
        (gw["metadata"] as Map<*, *>).containsKey("labels") shouldBe false
        @Suppress("UNCHECKED_CAST")
        val listeners = (gw["spec"] as Map<String, Any?>)["listeners"] as List<Map<String, Any?>>
        listeners.map { it["name"] } shouldBe listOf("tenant-team-a")
        listeners[0]["hostname"] shouldBe "*.team-a.apps.telos.internal"
    }

    @Test
    fun `대상 클러스터 - issuer 출처는 telos-ca Certificate 로 리스너 인증서를 발급한다`() {
        val cert = TargetClusterStep(mockk(), mockk(), settings).tenantTls("team-a", "alpha")
        cert["kind"] shouldBe "Certificate"
        cert["metadata"] shouldBe
            mapOf(
                "name" to "public-team-a-tls",
                "namespace" to "telos-gateway",
                "labels" to mapOf("telos.io/tenant" to "team-a", "telos.io/managed-by" to "telos-provisioner"),
            )
        cert["spec"] shouldBe
            mapOf(
                "secretName" to "public-team-a-tls",
                "issuerRef" to mapOf("kind" to "ClusterIssuer", "name" to "telos-ca"),
                "dnsNames" to listOf("*.team-a.apps.telos.internal"),
            )
    }

    @Test
    fun `대상 클러스터 - external 출처는 Certificate 대신 openbao-gateway ExternalSecret 이고 리스너는 그대로다 (N6 계약 D2)`() {
        val nhncloud =
            settings.copy(
                profile = "nhncloud",
                managementCluster = "mgmt-kr1",
                targetClusters = listOf("alpha-kr1"),
                deployEnvCluster = "alpha-kr1",
                domain = "telos-srep.cloud",
                tenantTlsSource = ProvisionerSettings.TenantTlsSource.EXTERNAL,
            )
        val cluster = mockk<ClusterOutPort>()
        val secrets = mockk<SecretsOutPort>()
        val applied = mutableListOf<Map<String, Any?>>()
        every { secrets.signingPublicKey("cosign-team-a") } returns "PEM"
        every { cluster.apply("alpha-kr1", capture(applied), false, any()) } returns ApplyOutcome.UNCHANGED
        TargetClusterStep(cluster, secrets, nhncloud).run(tenant.copy(targetClusters = listOf("alpha", "alpha-kr1")), false)
        kinds(applied) shouldBe
            listOf("ClusterSecretStore", "ExternalSecret", "ImageValidatingPolicy", "ClusterPolicy", "ExternalSecret", "Gateway")
        verify(exactly = 0) { cluster.apply("alpha", any(), any(), any()) }

        val es = applied[4]
        es["apiVersion"] shouldBe "external-secrets.io/v1"
        es["metadata"] shouldBe
            mapOf(
                "name" to "public-team-a-tls",
                "namespace" to "telos-gateway",
                "labels" to mapOf("telos.io/tenant" to "team-a", "telos.io/managed-by" to "telos-provisioner"),
            )
        es["spec"] shouldBe
            mapOf(
                "refreshInterval" to "1h",
                "secretStoreRef" to mapOf("kind" to "ClusterSecretStore", "name" to "openbao-gateway"),
                "target" to
                    mapOf(
                        "name" to "public-team-a-tls",
                        "creationPolicy" to "Owner",
                        "template" to mapOf("type" to "kubernetes.io/tls"),
                    ),
                "data" to
                    listOf(
                        mapOf(
                            "secretKey" to "tls.crt",
                            "remoteRef" to mapOf("key" to "clusters/alpha-kr1/tls/public-team-a", "property" to "tls.crt"),
                        ),
                        mapOf(
                            "secretKey" to "tls.key",
                            "remoteRef" to mapOf("key" to "clusters/alpha-kr1/tls/public-team-a", "property" to "tls.key"),
                        ),
                    ),
            )

        // 리스너 이름·인증서 참조는 출처와 상관없이 같다
        @Suppress("UNCHECKED_CAST")
        val listener = ((applied[5]["spec"] as Map<String, Any?>)["listeners"] as List<Map<String, Any?>>).single()
        listener["hostname"] shouldBe "*.team-a.apps.telos-srep.cloud"
        listener["tls"] shouldBe mapOf("mode" to "Terminate", "certificateRefs" to listOf(mapOf("name" to "public-team-a-tls")))
    }

    @Test
    fun `대상 클러스터 - 서명 키가 아직 없으면(드라이런) 검증 정책은 보고만, GitOps 저장소가 없으면 Gateway 없음`() {
        val cluster = mockk<ClusterOutPort>()
        val secrets = mockk<SecretsOutPort>()
        val applied = mutableListOf<Map<String, Any?>>()
        every { secrets.signingPublicKey("cosign-team-b") } returns null
        every { cluster.apply("alpha", capture(applied), true, any()) } returns ApplyOutcome.CREATED
        val result = TargetClusterStep(cluster, secrets, settings).run(TenantSpec(TenantId("team-b"), null), true)
        result.outcome shouldBe ReconcileOutcome.CREATED
        result.detail!! shouldContain "서명 키 생성 뒤"
        kinds(applied) shouldBe listOf("ClusterSecretStore", "ExternalSecret")
    }

    private val platform =
        TenantSpec(
            TenantId("platform"),
            "git@github.com:o/telos-gitops-platform.git",
            targetClusters = listOf("mgmt", "mgmt-kr1"),
        )
    private val portalPolicy = ResourceRef("policies.kyverno.io/v1", "ImageValidatingPolicy", "telos-verify-portal")

    @Test
    fun `플랫폼 테넌트 - Management 포털 검증 정책은 공개키(spec attestors)만 보낸다 (ADR 0027)`() {
        val cluster = mockk<ClusterOutPort>()
        val secrets = mockk<SecretsOutPort>()
        val applied = mutableListOf<Map<String, Any?>>()
        every { secrets.signingPublicKey("cosign-platform") } returns "PEM"
        every { cluster.get("mgmt", portalPolicy) } returns mapOf("kind" to "ImageValidatingPolicy")
        every { cluster.apply("mgmt", capture(applied), false, null) } returns ApplyOutcome.UPDATED
        val result = TargetClusterStep(cluster, secrets, settings).run(platform, false)
        result.outcome shouldBe ReconcileOutcome.UPDATED
        result.detail!! shouldContain "telos-verify-portal 공개키"
        // 대상 클러스터 테넌트 오브젝트는 만들지 않는다 (플랫폼 테넌트의 대상은 Management 뿐)
        applied.size shouldBe 1
        applied[0] shouldBe
            mapOf(
                "apiVersion" to "policies.kyverno.io/v1",
                "kind" to "ImageValidatingPolicy",
                "metadata" to mapOf("name" to "telos-verify-portal"),
                "spec" to
                    mapOf(
                        "attestors" to
                            listOf(
                                mapOf(
                                    "name" to "cosign",
                                    "cosign" to mapOf("key" to mapOf("data" to "PEM"), "ctlog" to mapOf("insecureIgnoreTlog" to true)),
                                ),
                            ),
                    ),
            )
    }

    @Test
    fun `플랫폼 테넌트 - 포털 정책이 아직 없으면 만들지 않고 알린다, 서명 키가 없으면(드라이런) 보고만`() {
        val cluster = mockk<ClusterOutPort>()
        val secrets = mockk<SecretsOutPort>()
        every { secrets.signingPublicKey("cosign-platform") } returns "PEM"
        every { cluster.get("mgmt", portalPolicy) } returns null
        val absent = TargetClusterStep(cluster, secrets, settings).run(platform, false)
        absent.outcome shouldBe ReconcileOutcome.UNCHANGED
        absent.detail!! shouldContain "건너뜀"
        verify(exactly = 0) { cluster.apply(any(), any(), any(), any()) }

        every { secrets.signingPublicKey("cosign-platform") } returns null
        val noKey = TargetClusterStep(cluster, secrets, settings).run(platform, true)
        noKey.outcome shouldBe ReconcileOutcome.CREATED
        noKey.detail!! shouldContain "서명 키 생성 뒤"
        verify(exactly = 1) { cluster.get(any(), any()) }
    }

    private val opA = "11111111-1111-1111-1111-111111111111"
    private val opB = "22222222-2222-2222-2222-222222222222"
    private val withOperators = settings.copy(operatorTeams = mapOf(opA to listOf("platform"), opB to listOf("team-a", "platform")))

    @Test
    fun `신원 - 그룹을 만들 때 그 팀 운영자 소속도 넣고 생성으로 보고한다 (2026-11-25 결정)`() {
        val identity = mockk<IdentityOutPort>(relaxUnitFun = true)
        val created = TeamGroup("g1", "tenant-platform", "telos-managed tenant=platform")
        every { identity.findGroup("tenant-platform") } returns null
        every { identity.createGroup("tenant-platform", "telos-managed tenant=platform") } returns created
        val result = IdentityStep(identity, withOperators).run(platform, false)
        result.outcome shouldBe ReconcileOutcome.CREATED
        result.detail!! shouldContain "운영자 소속 2명"
        verify { identity.addMember(created, opA) }
        verify { identity.addMember(created, opB) }
    }

    @Test
    fun `신원 - 있는 그룹은 운영자 소속을 멱등으로 넣고 변경으로 보고하지 않는다, 다른 팀 운영자는 넣지 않는다`() {
        val identity = mockk<IdentityOutPort>(relaxUnitFun = true)
        val group = TeamGroup("g2", "tenant-team-a", "telos-managed tenant=team-a")
        every { identity.findGroup("tenant-team-a") } returns group
        IdentityStep(identity, withOperators).run(tenant, false).outcome shouldBe ReconcileOutcome.UNCHANGED
        verify(exactly = 1) { identity.addMember(group, opB) }
        verify(exactly = 0) { identity.addMember(group, opA) }
    }

    @Test
    fun `신원 - 드라이런은 그룹을 만들지도 소속을 넣지도 않고 보고만 한다`() {
        val identity = mockk<IdentityOutPort>()
        every { identity.findGroup("tenant-platform") } returns null
        val result = IdentityStep(identity, withOperators).run(platform, true)
        result.outcome shouldBe ReconcileOutcome.CREATED
        result.detail!! shouldContain "운영자 소속 2명"
        verify(exactly = 0) { identity.createGroup(any(), any()) }
        verify(exactly = 0) { identity.addMember(any(), any()) }
    }

    private val app = AppSpec(TenantId("team-a"), AppName("web"), listOf("team-a"), listOf("alpha"), "git@github.com:o/web-src.git")

    @Test
    fun `CI - 테넌트 폴더 조각이 없으면 CI_ENGINE_NOT_READY`() {
        val cluster = mockk<ClusterOutPort>()
        every { cluster.get("mgmt", any()) } returns null
        shouldThrow<ReconcileStepException> { CiPipelineStep(cluster, settings).run(app, true) }.code shouldBe
            ProvisionerErrorCode.CI_ENGINE_NOT_READY
        verify(exactly = 0) { cluster.apply(any(), any(), any()) }
    }

    @Test
    fun `CI - 앱 조각은 sidecar 라벨, 테넌트 조각 뒤 순서, 달러 기호 없음, 키 값 없음`() {
        val cluster = mockk<ClusterOutPort>()
        val applied = mutableListOf<Map<String, Any?>>()
        every { cluster.get("mgmt", any()) } returns mapOf("kind" to "ConfigMap")
        every { cluster.apply("mgmt", capture(applied), false) } returns ApplyOutcome.CREATED
        CiPipelineStep(cluster, settings).run(app, false).outcome shouldBe ReconcileOutcome.CREATED
        val cm = applied.single()

        @Suppress("UNCHECKED_CAST")
        val meta = cm["metadata"] as Map<String, Any?>
        meta["name"] shouldBe "jenkins-casc-team-a-app-web"
        meta["namespace"] shouldBe "telos-jenkins"
        (meta["labels"] as Map<*, *>)["jenkins-jenkins-config"] shouldBe "true"
        @Suppress("UNCHECKED_CAST")
        val data = cm["data"] as Map<String, String>
        data.keys.single() shouldBe "telos-team-a-10-app-web.yaml"
        ("telos-team-a-00-tenant.yaml" < data.keys.single()) shouldBe true
        val body = data.values.single()
        body shouldNotContain "$"
        body shouldContain "remote('git@github.com:o/web-src.git')"
        body shouldContain "telosReadKey('tenants/team-a/source-control/web')"
        body shouldContain "auth/jwt-telos-mgmt/login"
        body shouldContain "multibranchPipelineJob('team-a/web')"
        body shouldContain "scriptPath('Jenkinsfile')"
    }

    @Test
    fun `CI - 한 저장소의 앱마다 Jenkinsfile 경로를 쓰고, 경로는 허용 문자만 (스크립트 주입 방지)`() {
        val cluster = mockk<ClusterOutPort>()
        val applied = mutableListOf<Map<String, Any?>>()
        every { cluster.get("mgmt", any()) } returns mapOf("kind" to "ConfigMap")
        every { cluster.apply("mgmt", capture(applied), false) } returns ApplyOutcome.CREATED
        CiPipelineStep(cluster, settings).run(app.copy(jenkinsfile = "frontend/Jenkinsfile"), false)

        @Suppress("UNCHECKED_CAST")
        (applied.single()["data"] as Map<String, String>).values.single() shouldContain "scriptPath('frontend/Jenkinsfile')"
        listOf("../Jenkinsfile", "a/../b", "/etc/passwd", "Jenkins'file", "a//b", "a\\b", "x".repeat(201)).forEach { bad ->
            shouldThrow<ReconcileStepException> { CiPipelineStep.safeJenkinsfile(bad) }.code shouldBe
                ProvisionerErrorCode.SOURCE_REPOSITORY_INVALID
        }
        CiPipelineStep.safeJenkinsfile("portal-app/Jenkinsfile") shouldBe "portal-app/Jenkinsfile"
    }

    @Test
    fun `CI - source repo 는 GitHub 이고 owner·repo 는 허용 문자만 (스크립트 주입 방지)`() {
        CiPipelineStep.safeRepository("git@github.com:o/web-src.git") shouldBe ScmRepository("o", "web-src")
        listOf(
            "git@github.com:o/web');System.exit(0);//.git",
            "git@gitlab.com:o/web.git",
            "git@github.com:o/we\\b.git",
            "not-a-url",
        ).forEach { url ->
            shouldThrow<ReconcileStepException> { CiPipelineStep.safeRepository(url) }.code shouldBe
                ProvisionerErrorCode.SOURCE_REPOSITORY_INVALID
        }
    }
}
