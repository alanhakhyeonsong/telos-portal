package io.telos.portal.provisioner.application.port.outbound.registry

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
