package io.telos.portal.provisioner.application.port.outbound

/** 테넌트 레지스트리 프로젝트·robot·멤버 (design.md §3.15.2 container-registry). 1차 구현은 Harbor. */
interface ContainerRegistryOutPort {
    fun findProject(name: String): RegistryProject?

    fun createProject(name: String): RegistryProject

    fun immutableTagPatterns(project: RegistryProject): List<String>

    fun addImmutableTagRule(
        project: RegistryProject,
        pattern: String,
    )

    fun listRobots(project: RegistryProject): List<RegistryRobot>

    /** 비밀값은 이 응답에서만 받는다. 호출자는 바로 비밀 저장소에 쓴다 */
    fun createRobot(
        project: RegistryProject,
        spec: RobotSpec,
    ): RobotCredential

    fun deleteRobot(robot: RegistryRobot)

    fun listGroupMembers(project: RegistryProject): List<GroupMember>

    fun addGroupMember(
        project: RegistryProject,
        group: String,
        role: MemberRole,
    )

    fun updateGroupMemberRole(
        project: RegistryProject,
        member: GroupMember,
        role: MemberRole,
    )
}

data class RegistryProject(
    val id: Long,
    val name: String,
    val public: Boolean,
)

enum class RobotAccess { PULL, PUSH }

data class RobotSpec(
    /** 프로젝트 안 이름 (예: ci-push, pull) */
    val name: String,
    val access: Set<RobotAccess>,
    val durationDays: Int,
    val description: String,
)

data class RegistryRobot(
    val id: Long,
    /** 레지스트리가 붙인 전체 이름 (예: robot$team+ci-push) */
    val fullName: String,
    /** 프로젝트 안 이름 */
    val name: String,
    val access: Set<RobotAccess>,
    /** epoch 초. 만료 없음이면 null */
    val expiresAt: Long?,
    val description: String,
)

/** password 는 toString 에 나오지 않는다 */
class RobotCredential(
    val robot: RegistryRobot,
    val username: String,
    val password: String,
) {
    override fun toString(): String = "RobotCredential(username=$username, password=<REDACTED>)"
}

enum class MemberRole { PROJECT_ADMIN, MAINTAINER, DEVELOPER, GUEST, LIMITED_GUEST }

data class GroupMember(
    val id: Long,
    val group: String,
    val role: MemberRole,
)
