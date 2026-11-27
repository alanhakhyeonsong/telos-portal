package io.telos.portal.provisioner.live

import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.collections.shouldNotBeEmpty
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.kotest.matchers.string.shouldContain
import io.telos.portal.provisioner.adapter.cluster.kubernetesOut.KubernetesClusterAdapter
import io.telos.portal.provisioner.adapter.common.config.ProvisionerToolsConfig
import io.telos.portal.provisioner.adapter.common.config.ProvisionerToolsProperties
import io.telos.portal.provisioner.adapter.git.jgitOut.JGitRepositoryAdapter
import io.telos.portal.provisioner.adapter.identity.keycloakOut.KeycloakIdentityAdapter
import io.telos.portal.provisioner.adapter.registry.harborOut.HarborContainerRegistryAdapter
import io.telos.portal.provisioner.adapter.scm.githubOut.GitHubScmVendorAdapter
import io.telos.portal.provisioner.adapter.secrets.openbaoOut.OpenBaoSecretsAdapter
import io.telos.portal.provisioner.application.port.outbound.cluster.ResourceRef
import io.telos.portal.provisioner.application.port.outbound.git.RepositoryRef
import io.telos.portal.provisioner.application.port.outbound.scm.ScmRepository
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance

/**
 * 로컬 프로필 읽기 스모크 (5-4 P4 완료 확인). 쓰기는 하지 않는다. 프로비저너 신원 그대로 쓴다.
 * 환경 변수(실행 스크립트가 port-forward 뒤에 준다): TELOS_OPENBAO_URL, TELOS_HARBOR_URL, TELOS_KEYCLOAK_URL,
 * TELOS_PROVISIONER_DIR($TELOS_STATE_DIR/provisioner), TELOS_GITHUB_OWNER
 */
@Tag("live")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class LiveReadSmokeTest {
    private fun env(name: String) = requireNotNull(System.getenv(name)) { "$name 가 없다 (live 시험은 실행 스크립트로 돌린다)" }

    private val dir = env("TELOS_PROVISIONER_DIR")
    private val owner = env("TELOS_GITHUB_OWNER")
    private val props =
        ProvisionerToolsProperties(
            openbaoUrl = env("TELOS_OPENBAO_URL"),
            wrapFile = "$dir/openbao-secret-id.wrap",
            harborUrl = env("TELOS_HARBOR_URL"),
            keycloakUrl = env("TELOS_KEYCLOAK_URL"),
            kubeconfig = "$dir/kubeconfig",
            clusters = mapOf("mgmt" to "telos-local-mgmt", "alpha" to "telos-local-alpha"),
        )
    private val config = ProvisionerToolsConfig()
    private val openBao = config.openBaoClient(props)
    private val scm = GitHubScmVendorAdapter(config.gitHubAppClient(props, openBao))

    @AfterAll
    fun revoke() = openBao.revokeSelf()

    @Test
    fun `비밀 저장소 - 테넌트 자격 증명 키 모양 (값은 보지 않는다)`() {
        val secrets = OpenBaoSecretsAdapter(openBao)
        // pull 은 5-1 이관 때 Secret 모양 그대로다. 원시 값 정리는 넘겨받기(P5)에서 한다
        secrets.read("tenants/team-sample/container-registry/pull")!!.keys shouldBe setOf(".dockerconfigjson")
        secrets.read("tenants/team-sample/container-registry/ci-push")!!.keys shouldBe setOf("username", "password")
        secrets.read("tenants/team-sample/none") shouldBe null
    }

    @Test
    fun `레지스트리 - 테넌트 프로젝트와 robot, 운영자 그룹 멤버`() {
        val registry = HarborContainerRegistryAdapter(config.harborClient(props, openBao))
        val project = registry.findProject("team-sample")!!
        registry.listRobots(project).map { it.name } shouldContain "ci-push"
        registry.listGroupMembers(project).map { it.group } shouldContain "telos-viewers"
        registry.findProject("telos-verify-none") shouldBe null
    }

    @Test
    fun `신원 - 시스템 그룹은 보이지 않는다`() {
        KeycloakIdentityAdapter(config.keycloakAdminClient(props, openBao)).findGroup("telos-operators") shouldBe null
    }

    @Test
    fun `저장소 벤더 - 설치, 보호 브랜치, deploy key`() {
        val repo = ScmRepository(owner, "telos-gitops-team-sample")
        scm.findInstallation(repo) shouldNotBe null
        scm.findInstallation(ScmRepository(owner, "telos-platform")) shouldBe null
        scm.branchProtected(repo, "main") shouldBe false
        scm.listDeployKeys(repo).shouldNotBeEmpty()
    }

    @Test
    fun `Git - 원하는 상태(tenants 파일, app 목록)를 원격에서 읽는다`() {
        val git = JGitRepositoryAdapter(scm)
        git.readFile(RepositoryRef("git@github.com:$owner/telos-gitops.git"), "tenants/team-sample.yaml")!! shouldContain "id: team-sample"
        git.listDirectories(RepositoryRef("git@github.com:$owner/telos-gitops-team-sample.git"), "apps") shouldContain "sample-app"
    }

    @Test
    fun `클러스터 - 빌드 ConfigMap 과 앱 네임스페이스`() {
        val cluster = KubernetesClusterAdapter(config.clusterClients(props, openBao))
        cluster.namespaceExists("alpha", "app-team-sample-sample-app") shouldBe true
        cluster.get("mgmt", ResourceRef("v1", "ConfigMap", "telos-build-sources", "telos-build-team-sample")) shouldNotBe null
    }
}
