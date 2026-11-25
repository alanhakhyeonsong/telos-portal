package io.telos.portal.provisioner.application

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import io.telos.portal.provisioner.application.port.outbound.cluster.ApplyOutcome
import io.telos.portal.provisioner.application.port.outbound.cluster.ClusterOutPort
import io.telos.portal.provisioner.application.port.outbound.crypto.SshKeyOutPort
import io.telos.portal.provisioner.application.port.outbound.crypto.SshKeyPair
import io.telos.portal.provisioner.application.port.outbound.registry.ContainerRegistryOutPort
import io.telos.portal.provisioner.application.port.outbound.registry.GroupMember
import io.telos.portal.provisioner.application.port.outbound.registry.MemberRole
import io.telos.portal.provisioner.application.port.outbound.registry.RegistryProject
import io.telos.portal.provisioner.application.port.outbound.registry.RegistryRobot
import io.telos.portal.provisioner.application.port.outbound.registry.RobotAccess
import io.telos.portal.provisioner.application.port.outbound.registry.RobotCredential
import io.telos.portal.provisioner.application.port.outbound.scm.DeployKey
import io.telos.portal.provisioner.application.port.outbound.scm.ScmInstallation
import io.telos.portal.provisioner.application.port.outbound.scm.ScmRepository
import io.telos.portal.provisioner.application.port.outbound.scm.ScmVendorOutPort
import io.telos.portal.provisioner.application.port.outbound.secrets.MachineRole
import io.telos.portal.provisioner.application.port.outbound.secrets.SecretsOutPort
import io.telos.portal.provisioner.application.service.step.AppNamespaceStep
import io.telos.portal.provisioner.application.service.step.BuildNamespaceStep
import io.telos.portal.provisioner.application.service.step.RegistryStep
import io.telos.portal.provisioner.application.service.step.SigningAndAccessStep
import io.telos.portal.provisioner.application.service.step.StepChanges
import io.telos.portal.provisioner.application.service.support.ProvisionerSettings
import io.telos.portal.provisioner.application.service.support.RepositoryConnector
import io.telos.portal.provisioner.domain.exception.CatalogInvalidException
import io.telos.portal.provisioner.domain.exception.ProvisionerErrorCode
import io.telos.portal.provisioner.domain.exception.ReconcileStepException
import io.telos.portal.provisioner.domain.model.AppName
import io.telos.portal.provisioner.domain.model.AppSpec
import io.telos.portal.provisioner.domain.model.ReconcileOutcome
import io.telos.portal.provisioner.domain.model.ReconcileStep
import io.telos.portal.provisioner.domain.model.TenantId
import io.telos.portal.provisioner.domain.model.TenantSpec
import org.junit.jupiter.api.Test
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.util.Base64

class ReconcileStepsTest {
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
    private val now = Instant.parse("2026-11-23T00:00:00Z")
    private val clock = Clock.fixed(now, ZoneOffset.UTC)
    private val project = RegistryProject(10, "team-a", false)

    private fun dockerConfig(user: String) =
        """{"auths": {"harbor.telos.internal": {"auth": "${Base64.getEncoder().encodeToString("$user:p".toByteArray())}"}}}"""

    private fun robot(
        name: String,
        access: Set<RobotAccess>,
        expiresAt: Long? = now.epochSecond + 60 * 86_400,
    ) = RegistryRobot(1, "robot\$team-a+$name", name, access, expiresAt, "d")

    private fun registryWithEverything(): Pair<ContainerRegistryOutPort, SecretsOutPort> {
        val registry = mockk<ContainerRegistryOutPort>(relaxed = true)
        val secrets = mockk<SecretsOutPort>(relaxed = true)
        every { registry.findProject("team-a") } returns project
        every { registry.scanOnPush(project) } returns true
        every { registry.immutableTagPatterns(project) } returns listOf("*-*-*")
        every { registry.listGroupMembers(project) } returns
            listOf(GroupMember(1, "telos-viewers", MemberRole.LIMITED_GUEST), GroupMember(2, "telos-operators", MemberRole.GUEST))
        every { registry.listRobots(project) } returns
            listOf(robot("ci-push", setOf(RobotAccess.PUSH, RobotAccess.PULL)), robot("pull", setOf(RobotAccess.PULL)))
        every { secrets.read("tenants/team-a/container-registry/ci-push") } returns
            mapOf("username" to "robot\$team-a+ci-push", "password" to "x")
        every { secrets.read("tenants/team-a/container-registry/pull") } returns
            mapOf(".dockerconfigjson" to dockerConfig("robot\$team-a+pull"))
        return registry to secrets
    }

    @Test
    fun `레지스트리 - 모두 맞으면 UNCHANGED 이고 쓰기가 없다 (멱등, 넘겨받기)`() {
        val (registry, secrets) = registryWithEverything()
        RegistryStep(registry, secrets, settings, clock).run(tenant, dryRun = false).outcome shouldBe ReconcileOutcome.UNCHANGED
        verify(exactly = 0) { registry.createRobot(any(), any()) }
        verify(exactly = 0) { secrets.write(any(), any()) }
    }

    @Test
    fun `레지스트리 - 만료 14일 안 robot 은 지우고 다시 만들어 pull KV 를 dockerconfigjson 으로 쓴다`() {
        val (registry, secrets) = registryWithEverything()
        val old = robot("pull", setOf(RobotAccess.PULL), expiresAt = now.epochSecond + 13 * 86_400)
        every { registry.listRobots(project) } returns listOf(robot("ci-push", setOf(RobotAccess.PUSH, RobotAccess.PULL)), old)
        every { registry.createRobot(project, any()) } answers { RobotCredential(old, "robot\$team-a+pull", "new") }
        val data = slot<Map<String, String>>()
        every { secrets.write("tenants/team-a/container-registry/pull", capture(data)) } returns Unit
        val result = RegistryStep(registry, secrets, settings, clock).run(tenant, dryRun = false)
        result.outcome shouldBe ReconcileOutcome.UPDATED
        result.detail!! shouldContain "만료 14일 전"
        verify { registry.deleteRobot(old) }
        data.captured.keys shouldBe setOf(".dockerconfigjson")
        data.captured.getValue(".dockerconfigjson") shouldBe
            dockerConfig("robot\$team-a+pull").replace(":p", ":new").let {
                """{"auths": {"harbor.telos.internal": {"auth": "${Base64.getEncoder().encodeToString(
                    "robot\$team-a+pull:new".toByteArray(),
                )}"}}}"""
            }
    }

    @Test
    fun `레지스트리 - 드라이런은 없는 프로젝트를 CREATED 로 보고하고 아무것도 만들지 않는다`() {
        val registry = mockk<ContainerRegistryOutPort>(relaxed = true)
        every { registry.findProject("team-a") } returns null
        RegistryStep(registry, mockk(relaxed = true), settings, clock).run(tenant, dryRun = true).outcome shouldBe ReconcileOutcome.CREATED
        verify(exactly = 0) { registry.createProject(any()) }
    }

    @Test
    fun `레지스트리 - push 때 취약점 스캔이 꺼져 있으면 켜고 UPDATED`() {
        val (registry, secrets) = registryWithEverything()
        every { registry.scanOnPush(project) } returns false
        val result = RegistryStep(registry, secrets, settings, clock).run(tenant, dryRun = false)
        result.outcome shouldBe ReconcileOutcome.UPDATED
        result.detail!! shouldContain "취약점 스캔"
        verify(exactly = 1) { registry.enableScanOnPush(project) }
    }

    @Test
    fun `레지스트리 - 드라이런은 꺼진 취약점 스캔을 보고만 하고 켜지 않는다`() {
        val (registry, secrets) = registryWithEverything()
        every { registry.scanOnPush(project) } returns false
        RegistryStep(registry, secrets, settings, clock).run(tenant, dryRun = true).outcome shouldBe ReconcileOutcome.UPDATED
        verify(exactly = 0) { registry.enableScanOnPush(any()) }
    }

    @Test
    fun `레지스트리 - 운영자 그룹 역할이 다르면 바꾼다`() {
        val (registry, secrets) = registryWithEverything()
        every { registry.listGroupMembers(project) } returns listOf(GroupMember(1, "telos-viewers", MemberRole.GUEST))
        val result = RegistryStep(registry, secrets, settings, clock).run(tenant, dryRun = false)
        result.outcome shouldBe ReconcileOutcome.CREATED // telos-operators 추가
        verify { registry.updateGroupMemberRole(project, GroupMember(1, "telos-viewers", MemberRole.GUEST), MemberRole.LIMITED_GUEST) }
        verify { registry.addGroupMember(project, "telos-operators", MemberRole.GUEST) }
    }

    private val repo = ScmRepository("o", "telos-gitops-team-a")

    private fun connector(
        scm: ScmVendorOutPort,
        secrets: SecretsOutPort,
        keys: SshKeyOutPort,
        required: Boolean = false,
    ) = RepositoryConnector(scm, secrets, keys, settings.copy(branchProtectionRequired = required))

    @Test
    fun `저장소 - 미설치는 SCM_APP_NOT_INSTALLED, 보호 필수인데 없으면 BRANCH_NOT_PROTECTED`() {
        val scm = mockk<ScmVendorOutPort>()
        every { scm.findInstallation(repo) } returns null
        shouldThrow<ReconcileStepException> { connector(scm, mockk(), mockk()).check("git@github.com:o/telos-gitops-team-a.git") }
            .code shouldBe ProvisionerErrorCode.SCM_APP_NOT_INSTALLED
        every { scm.findInstallation(repo) } returns ScmInstallation(7)
        every { scm.branchProtected(repo, "main") } returns false
        shouldThrow<ReconcileStepException> {
            connector(
                scm,
                mockk(),
                mockk(),
                required = true,
            ).check("git@github.com:o/telos-gitops-team-a.git")
        }.code shouldBe ProvisionerErrorCode.BRANCH_NOT_PROTECTED
        connector(scm, mockk(), mockk()).check("git@github.com:o/telos-gitops-team-a.git").second!! shouldContain "프로필 예외"
    }

    @Test
    fun `저장소 - KV 개인키의 공개키가 이미 등록돼 있으면 아무것도 하지 않는다 (넘겨받기)`() {
        val scm = mockk<ScmVendorOutPort>(relaxed = true)
        val secrets = mockk<SecretsOutPort>(relaxed = true)
        val keys = mockk<SshKeyOutPort>()
        every { secrets.read("p") } returns mapOf("sshPrivateKey" to "PRIV", "type" to "git", "url" to "u")
        every { keys.publicKeyOf("PRIV") } returns "ssh-ed25519 AAA"
        every { scm.listDeployKeys(repo) } returns listOf(DeployKey(1, "telos-local-argocd (read-only)", "ssh-ed25519 AAA", true))
        val changes = StepChanges(ReconcileStep.GITOPS_REPOSITORY)
        connector(
            scm,
            secrets,
            keys,
        ).ensureDeployKey(repo, "p", "sshPrivateKey", false, "t", "c", true, mapOf("type" to "git", "url" to "u"), false, changes)
        changes.result().outcome shouldBe ReconcileOutcome.UNCHANGED
        verify(exactly = 0) { scm.addDeployKey(any(), any()) }
        verify(exactly = 0) { secrets.write(any(), any()) }
    }

    @Test
    fun `저장소 - KV 가 없으면 키를 만들고 끝 줄바꿈 규칙대로 쓴 뒤 공개키를 등록한다`() {
        val scm = mockk<ScmVendorOutPort>(relaxed = true)
        val secrets = mockk<SecretsOutPort>(relaxed = true)
        val keys = mockk<SshKeyOutPort>()
        every { secrets.read(any()) } returns null
        every { keys.generate("c") } returns SshKeyPair("KEY\n", "ssh-ed25519 NEW")
        val written = mutableListOf<Map<String, String>>()
        every { secrets.write(any(), capture(written)) } returns Unit
        val changes = StepChanges(ReconcileStep.GITOPS_REPOSITORY)
        val c = connector(scm, secrets, keys)
        c.ensureDeployKey(repo, "a", "sshPrivateKey", false, "t", "c", true, mapOf("type" to "git"), false, changes)
        c.ensureDeployKey(repo, "b", "ssh-privatekey", true, "t", "c", false, emptyMap(), false, changes)
        written[0] shouldBe mapOf("type" to "git", "sshPrivateKey" to "KEY")
        written[1] shouldBe mapOf("ssh-privatekey" to "KEY\n")
        changes.result().outcome shouldBe ReconcileOutcome.CREATED
    }

    @Test
    fun `서명·접근 - 정책 본문과 역할이 같으면 UNCHANGED, 다르면 다시 쓴다`() {
        val secrets = mockk<SecretsOutPort>(relaxed = true)
        val body =
            "path \"kv/data/tenants/team-a/container-registry/pull\" { capabilities = [\"read\"] }\n" +
                "path \"kv/data/tenants/team-a/apps/*\" { capabilities = [\"read\"] }\n"
        val role =
            MachineRole(
                "system:serviceaccount:telos-external-secrets:external-secrets",
                listOf("openbao"),
                listOf("eso-telos-alpha-team-a"),
                600,
            )
        every { secrets.signingKeyExists("cosign-team-a") } returns true
        every { secrets.readPolicy("eso-telos-alpha-team-a") } returns body.trimEnd()
        every { secrets.readMachineRole("alpha", "eso-team-a") } returns role
        SigningAndAccessStep(secrets, settings).run(tenant, false).outcome shouldBe ReconcileOutcome.UNCHANGED
        every { secrets.readMachineRole("alpha", "eso-team-a") } returns role.copy(tokenTtlSeconds = 60)
        SigningAndAccessStep(secrets, settings).run(tenant, false).outcome shouldBe ReconcileOutcome.UPDATED
        verify { secrets.writeMachineRole("alpha", "eso-team-a", role) }
    }

    @Test
    fun `빌드 네임스페이스 - 없으면 실패, 있으면 GitOps 저장소가 있는 테넌트는 8개 키`() {
        val cluster = mockk<ClusterOutPort>()
        every { cluster.namespaceExists("mgmt", "telos-build-team-a") } returns false
        shouldThrow<ReconcileStepException> { BuildNamespaceStep(cluster, settings).run(tenant, false) }
            .code shouldBe ProvisionerErrorCode.BUILD_NAMESPACE_NOT_READY
        every { cluster.namespaceExists("mgmt", "telos-build-team-a") } returns true
        val manifest = slot<Map<String, Any?>>()
        every { cluster.apply("mgmt", capture(manifest), true) } returns ApplyOutcome.UNCHANGED
        BuildNamespaceStep(cluster, settings).run(tenant, true).outcome shouldBe ReconcileOutcome.UNCHANGED
        @Suppress("UNCHECKED_CAST")
        (manifest.captured["data"] as Map<String, String>).keys shouldBe
            setOf(
                "REGISTRY_HOST",
                "REGISTRY_PROJECT",
                "ca.crt",
                "buildkitd.toml",
                "GITOPS_REPO",
                "GITOPS_BRANCH",
                "DEPLOY_ENV",
                "ssh_known_hosts",
            )
        BuildNamespaceStep(cluster, settings).run(tenant.copy(gitopsRepo = null), true)
        @Suppress("UNCHECKED_CAST")
        (manifest.captured["data"] as Map<String, String>).size shouldBe 4
    }

    @Test
    fun `앱 네임스페이스 - Argo CD 감시 목록에 더하기만 하고 자리표시는 뺀다`() {
        val cluster = mockk<ClusterOutPort>()
        val secrets = mockk<SecretsOutPort>(relaxed = true)
        every { cluster.apply("alpha", any(), any()) } returns ApplyOutcome.UNCHANGED
        every { cluster.namespaceExists("alpha", "app-team-a-web") } returns true
        val app = AppSpec(TenantId("team-a"), AppName("web"), listOf("team-a"), listOf("alpha"), null)
        val path = AppNamespaceStep.argoNamespacesPath("alpha")
        val step = AppNamespaceStep(cluster, secrets, settings)

        // 이미 있으면 쓰지 않는다 (두 번째 실행 변경 0)
        every { secrets.read(path) } returns mapOf("namespaces" to "app-team-a-web,app-team-b-api")
        step.run(app, false).outcome shouldBe ReconcileOutcome.UNCHANGED
        verify(exactly = 0) { secrets.write(path, any()) }

        // 드라이런은 보고만 한다
        every { secrets.read(path) } returns mapOf("namespaces" to "telos-argocd")
        step.run(app, true).outcome shouldBe ReconcileOutcome.UPDATED
        verify(exactly = 0) { secrets.write(path, any()) }

        // 자리표시를 빼고 정렬해 더한다. 다른 테넌트 항목은 남긴다
        every { secrets.read(path) } returns mapOf("namespaces" to "telos-argocd,app-team-b-api")
        step.run(app, false).outcome shouldBe ReconcileOutcome.UPDATED
        verify { secrets.write(path, mapOf("namespaces" to "app-team-a-web,app-team-b-api")) }

        // 경로가 없으면 만든다
        every { secrets.read(path) } returns null
        step.run(app, false).outcome shouldBe ReconcileOutcome.CREATED
        verify { secrets.write(path, mapOf("namespaces" to "app-team-a-web")) }
    }

    @Test
    fun `앱 네임스페이스 - 드라이런에서 새 네임스페이스면 안의 리소스는 서버 dry-run 없이 생성 예정`() {
        val cluster = mockk<ClusterOutPort>()
        val secrets = mockk<SecretsOutPort>(relaxed = true)
        val applied = mutableListOf<Map<String, Any?>>()
        every { cluster.namespaceExists("alpha", "app-team-a-web") } returns false
        every { cluster.apply("alpha", capture(applied), true) } returns ApplyOutcome.CREATED
        every { secrets.read(any()) } returns mapOf("namespaces" to "app-team-a-web")
        val app = AppSpec(TenantId("team-a"), AppName("web"), listOf("team-a"), listOf("alpha"), null)
        val result = AppNamespaceStep(cluster, secrets, settings).run(app, true)
        result.outcome shouldBe ReconcileOutcome.CREATED
        applied.map { it["kind"] } shouldBe listOf("Namespace")
        result.detail!! shouldContain "RoleBinding"
    }

    @Test
    fun `앱 네임스페이스 - 포털 런타임 조회 RoleBinding 은 조회 ClusterRole 을 포털 런타임 SA 에게만 묶는다`() {
        val cluster = mockk<ClusterOutPort>()
        val secrets = mockk<SecretsOutPort>(relaxed = true)
        val applied = mutableListOf<Map<String, Any?>>()
        every { cluster.namespaceExists("alpha", "app-team-a-web") } returns true
        every { cluster.apply("alpha", capture(applied), false) } returns ApplyOutcome.UNCHANGED
        every { secrets.read(any()) } returns mapOf("namespaces" to "app-team-a-web")
        val app = AppSpec(TenantId("team-a"), AppName("web"), listOf("team-a"), listOf("alpha"), null)
        AppNamespaceStep(cluster, secrets, settings).run(app, false)
        val rb = applied.single { it["kind"] == "RoleBinding" && (it["metadata"] as Map<*, *>)["name"] == "telos-portal-runtime-read" }
        (rb["metadata"] as Map<*, *>)["namespace"] shouldBe "app-team-a-web"
        rb["roleRef"] shouldBe
            mapOf("apiGroup" to "rbac.authorization.k8s.io", "kind" to "ClusterRole", "name" to "telos-portal-runtime-read")
        rb["subjects"] shouldBe listOf(mapOf("kind" to "ServiceAccount", "name" to "telos-portal-runtime", "namespace" to "telos-portal"))
    }

    @Test
    fun `앱 네임스페이스 - 다른 프로필 클러스터 id 는 무시한다 (N6 계약 D1)`() {
        val cluster = mockk<ClusterOutPort>(relaxed = true)
        val secrets = mockk<SecretsOutPort>(relaxed = true)
        every { cluster.namespaceExists("alpha", any()) } returns true
        every { cluster.apply("alpha", any(), false) } returns ApplyOutcome.UNCHANGED
        every { secrets.read(any()) } returns mapOf("namespaces" to "app-team-a-web")
        val app = AppSpec(TenantId("team-a"), AppName("web"), listOf("team-a"), listOf("alpha", "alpha-kr1"), null)
        AppNamespaceStep(cluster, secrets, settings).run(app, false)
        verify(exactly = 0) { cluster.apply("alpha-kr1", any(), any(), any()) }
        verify(exactly = 0) { cluster.namespaceExists("alpha-kr1", any()) }
        verify(exactly = 0) { secrets.read(AppNamespaceStep.argoNamespacesPath("alpha-kr1")) }
        verify(atLeast = 1) { cluster.apply("alpha", any(), false, any()) }

        // 아는 클러스터가 하나도 없으면 원본 데이터 오류다
        val other = app.copy(clusters = listOf("alpha-kr1"))
        shouldThrow<CatalogInvalidException> { AppNamespaceStep(cluster, secrets, settings).run(other, false) }
    }

    @Test
    fun `앱 네임스페이스 - Management 는 건너뛴다 (포털 네임스페이스는 telos-gitops 가 만든다)`() {
        val cluster = mockk<ClusterOutPort>(relaxed = true)
        val secrets = mockk<SecretsOutPort>(relaxed = true)
        every { cluster.namespaceExists("alpha", any()) } returns true
        every { cluster.apply("alpha", any(), false) } returns ApplyOutcome.UNCHANGED
        every { secrets.read(any()) } returns mapOf("namespaces" to "app-platform-portal-api")
        val app = AppSpec(TenantId("platform"), AppName("portal-api"), listOf("platform"), listOf("mgmt", "alpha"), null)
        AppNamespaceStep(cluster, secrets, settings).run(app, false)
        verify(exactly = 0) { cluster.apply("mgmt", any(), any(), any()) }
        verify(exactly = 0) { cluster.namespaceExists("mgmt", any()) }
        verify(atLeast = 1) { cluster.apply("alpha", any(), false, any()) }
    }
}
