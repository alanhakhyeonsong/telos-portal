package io.telos.portal.common.harbor

data class HarborProject(
    val id: Long,
    val name: String,
    val public: Boolean,
)

data class HarborRobot(
    val id: Long,
    /** robot$<project>+<name> */
    val name: String,
    val actions: Set<String>,
    val expiresAt: Long?,
    val description: String,
)

class HarborRobotSecret(
    val id: Long,
    val name: String,
    val secret: String,
    val expiresAt: Long?,
) {
    override fun toString(): String = "HarborRobotSecret(id=$id, name=$name, secret=<REDACTED>)"
}

data class HarborMember(
    val id: Long,
    val group: String,
    val roleId: Int,
)
