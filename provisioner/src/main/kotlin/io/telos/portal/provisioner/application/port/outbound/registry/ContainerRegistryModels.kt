package io.telos.portal.provisioner.application.port.outbound.registry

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
