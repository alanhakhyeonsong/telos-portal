package io.telos.portal.provisioner.application.port.outbound.registry

/** 테넌트 레지스트리 프로젝트·robot·멤버 (design.md §3.15.2 container-registry). 1차 구현은 Harbor. */
interface ContainerRegistryOutPort {
    /** 프로젝트(테넌트 이름과 같다). 없으면 null */
    fun findProject(name: String): RegistryProject?

    /** 프로젝트를 만든다. 공개 여부는 구현이 정하고 결과의 public 으로 알린다 */
    fun createProject(name: String): RegistryProject

    /** push 때 취약점 스캔이 켜져 있으면 true. 설정이 없으면 false (design.md §3.8, ADR 0029) */
    fun scanOnPush(project: RegistryProject): Boolean

    /** push 때 취약점 스캔을 켠다. 이미 켜져 있어도 실패하지 않는다. 차단(취약점 등급 기준 pull 거부)은 켜지 않는다 */
    fun enableScanOnPush(project: RegistryProject)

    /** 프로젝트에 걸린 불변 태그 규칙의 태그 패턴 */
    fun immutableTagPatterns(project: RegistryProject): List<String>

    /** pattern 에 맞는 태그를 덮어쓰지 못하게 하는 규칙을 더한다 */
    fun addImmutableTagRule(
        project: RegistryProject,
        pattern: String,
    )

    /** 프로젝트 robot 목록. 비밀값은 없다 */
    fun listRobots(project: RegistryProject): List<RegistryRobot>

    /** 비밀값은 이 응답에서만 받는다. 호출자는 바로 비밀 저장소에 쓴다 */
    fun createRobot(
        project: RegistryProject,
        spec: RobotSpec,
    ): RobotCredential

    /** 권한이 달라진 robot 을 다시 만들 때 지운다 */
    fun deleteRobot(robot: RegistryRobot)

    /** 프로젝트의 그룹 멤버. 역할을 알 수 없는 멤버는 뺀다 */
    fun listGroupMembers(project: RegistryProject): List<GroupMember>

    /** 그룹을 role 로 더한다 */
    fun addGroupMember(
        project: RegistryProject,
        group: String,
        role: MemberRole,
    )

    /** 이미 있는 그룹 멤버의 역할만 바꾼다 */
    fun updateGroupMemberRole(
        project: RegistryProject,
        member: GroupMember,
        role: MemberRole,
    )
}
