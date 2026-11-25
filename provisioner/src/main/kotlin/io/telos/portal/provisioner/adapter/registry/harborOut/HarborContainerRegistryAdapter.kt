package io.telos.portal.provisioner.adapter.registry.harborOut

import io.telos.portal.common.harbor.HarborClient
import io.telos.portal.common.harbor.HarborMetadata
import io.telos.portal.common.harbor.HarborRobot
import io.telos.portal.provisioner.ProvisionerEnabled
import io.telos.portal.provisioner.application.port.outbound.registry.ContainerRegistryOutPort
import io.telos.portal.provisioner.application.port.outbound.registry.GroupMember
import io.telos.portal.provisioner.application.port.outbound.registry.MemberRole
import io.telos.portal.provisioner.application.port.outbound.registry.RegistryProject
import io.telos.portal.provisioner.application.port.outbound.registry.RegistryRobot
import io.telos.portal.provisioner.application.port.outbound.registry.RobotAccess
import io.telos.portal.provisioner.application.port.outbound.registry.RobotCredential
import io.telos.portal.provisioner.application.port.outbound.registry.RobotSpec
import org.springframework.stereotype.Component

@Component
@ProvisionerEnabled
class HarborContainerRegistryAdapter(
    private val client: HarborClient,
) : ContainerRegistryOutPort {
    override fun findProject(name: String): RegistryProject? = client.findProject(name)?.let { RegistryProject(it.id, it.name, it.public) }

    override fun createProject(name: String): RegistryProject =
        client.createProject(name).let { RegistryProject(it.id, it.name, it.public) }

    override fun scanOnPush(project: RegistryProject): Boolean = client.projectMetadata(project.name)[HarborMetadata.AUTO_SCAN] == "true"

    override fun enableScanOnPush(project: RegistryProject) = client.setProjectMetadata(project.name, HarborMetadata.AUTO_SCAN, "true")

    override fun immutableTagPatterns(project: RegistryProject): List<String> = client.immutableTagPatterns(project.name)

    override fun addImmutableTagRule(
        project: RegistryProject,
        pattern: String,
    ) = client.addImmutableTagRule(project.name, pattern)

    override fun listRobots(project: RegistryProject): List<RegistryRobot> = client.listProjectRobots(project.id).map(::toRobot)

    override fun createRobot(
        project: RegistryProject,
        spec: RobotSpec,
    ): RobotCredential {
        val created =
            client.createProjectRobot(project.name, spec.name, spec.access.map { it.action }.toSet(), spec.durationDays, spec.description)
        val robot = RegistryRobot(created.id, created.name, shortName(created.name), spec.access, created.expiresAt, spec.description)
        return RobotCredential(robot, created.name, created.secret)
    }

    override fun deleteRobot(robot: RegistryRobot) = client.deleteRobot(robot.id)

    override fun listGroupMembers(project: RegistryProject): List<GroupMember> =
        client.listGroupMembers(project.name).mapNotNull { m -> roleOf(m.roleId)?.let { GroupMember(m.id, m.group, it) } }

    override fun addGroupMember(
        project: RegistryProject,
        group: String,
        role: MemberRole,
    ) = client.addGroupMember(project.name, group, roleIdOf(role))

    override fun updateGroupMemberRole(
        project: RegistryProject,
        member: GroupMember,
        role: MemberRole,
    ) = client.updateMemberRole(project.name, member.id, roleIdOf(role))

    companion object {
        /** Harbor 역할 ID (v2.x 고정값) */
        private val ROLE_IDS =
            mapOf(
                MemberRole.PROJECT_ADMIN to 1,
                MemberRole.DEVELOPER to 2,
                MemberRole.GUEST to 3,
                MemberRole.MAINTAINER to 4,
                MemberRole.LIMITED_GUEST to 5,
            )

        fun roleIdOf(role: MemberRole): Int = ROLE_IDS.getValue(role)

        fun roleOf(id: Int): MemberRole? = ROLE_IDS.entries.firstOrNull { it.value == id }?.key

        /** robot$<project>+<name> → <name> */
        fun shortName(fullName: String): String = fullName.substringAfter('+', fullName)

        private val RobotAccess.action: String
            get() = name.lowercase()

        private fun toRobot(r: HarborRobot) =
            RegistryRobot(
                id = r.id,
                fullName = r.name,
                name = shortName(r.name),
                access = r.actions.mapNotNull { a -> RobotAccess.entries.firstOrNull { it.action == a } }.toSet(),
                expiresAt = r.expiresAt,
                description = r.description,
            )
    }
}
