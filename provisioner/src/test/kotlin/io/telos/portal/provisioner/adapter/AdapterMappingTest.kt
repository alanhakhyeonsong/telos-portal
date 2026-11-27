package io.telos.portal.provisioner.adapter

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldNotContain
import io.mockk.every
import io.mockk.mockk
import io.telos.portal.common.harbor.HarborClient
import io.telos.portal.common.harbor.HarborMember
import io.telos.portal.common.harbor.HarborRobot
import io.telos.portal.common.harbor.HarborRobotSecret
import io.telos.portal.provisioner.adapter.cluster.kubernetesOut.ClusterClients
import io.telos.portal.provisioner.adapter.cluster.kubernetesOut.KubernetesClusterAdapter
import io.telos.portal.provisioner.adapter.git.jgitOut.JGitRepositoryAdapter
import io.telos.portal.provisioner.adapter.registry.harborOut.HarborContainerRegistryAdapter
import io.telos.portal.provisioner.application.port.outbound.registry.GroupMember
import io.telos.portal.provisioner.application.port.outbound.registry.MemberRole
import io.telos.portal.provisioner.application.port.outbound.registry.RegistryProject
import io.telos.portal.provisioner.application.port.outbound.registry.RobotAccess
import io.telos.portal.provisioner.application.port.outbound.registry.RobotSpec
import io.telos.portal.provisioner.application.port.outbound.scm.ScmRepository
import io.telos.portal.provisioner.application.port.outbound.scm.ScmVendorOutPort
import org.junit.jupiter.api.Test

class AdapterMappingTest {
    private val project = RegistryProject(10, "team-a", false)

    @Test
    fun `Harbor robot 이름과 동작을 계약 타입으로 바꾼다`() {
        val harbor = mockk<HarborClient>()
        every { harbor.listProjectRobots(10) } returns
            listOf(HarborRobot(5, "robot\$team-a+ci-push", setOf("push", "pull", "unknown"), null, "d"))
        val robot = HarborContainerRegistryAdapter(harbor).listRobots(project).single()
        robot.name shouldBe "ci-push"
        robot.access shouldBe setOf(RobotAccess.PUSH, RobotAccess.PULL)
    }

    @Test
    fun `robot 생성 결과의 비밀값은 toString 에 나오지 않는다`() {
        val harbor = mockk<HarborClient>()
        every { harbor.createProjectRobot("team-a", "pull", setOf("pull"), 90, "d") } returns
            HarborRobotSecret(6, "robot\$team-a+pull", "s3", 1)
        val cred = HarborContainerRegistryAdapter(harbor).createRobot(project, RobotSpec("pull", setOf(RobotAccess.PULL), 90, "d"))
        cred.username shouldBe "robot\$team-a+pull"
        cred.password shouldBe "s3"
        cred.toString() shouldNotContain "s3"
    }

    @Test
    fun `Harbor 역할 ID 와 멤버 역할을 오간다 (모르는 역할은 뺀다)`() {
        val harbor = mockk<HarborClient>()
        every { harbor.listGroupMembers("team-a") } returns listOf(HarborMember(1, "telos-viewers", 5), HarborMember(2, "x", 99))
        HarborContainerRegistryAdapter(harbor).listGroupMembers(project) shouldBe
            listOf(GroupMember(1, "telos-viewers", MemberRole.LIMITED_GUEST))
        HarborContainerRegistryAdapter.roleIdOf(MemberRole.GUEST) shouldBe 3
    }

    @Test
    fun `GitHub SSH 주소는 HTTPS 로 바꾸고 다른 주소는 그대로 둔다`() {
        val adapter = JGitRepositoryAdapter(mockk<ScmVendorOutPort> { every { gitAccessToken(any()) } returns "t" })
        adapter.httpsUrl("git@github.com:o/telos-gitops.git") shouldBe "https://github.com/o/telos-gitops.git"
        adapter.httpsUrl("file:///tmp/x.git") shouldBe "file:///tmp/x.git"
    }

    @Test
    fun `저장소 주소 파싱 (SSH, HTTPS, 잘못된 주소)`() {
        ScmRepository.fromUrl("git@github.com:o/r.git") shouldBe ScmRepository("o", "r")
        ScmRepository.fromUrl("https://github.com/o/r") shouldBe ScmRepository("o", "r")
        shouldThrow<IllegalArgumentException> { ScmRepository.fromUrl("o/r") }
    }

    @Test
    fun `설정에 없는 클러스터 ID 는 거부한다`() {
        shouldThrow<IllegalArgumentException> {
            KubernetesClusterAdapter(
                ClusterClients.fixed(emptyMap()),
            ).namespaceExists("nks-prod", "x")
        }
    }
}
