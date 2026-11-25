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

data class HarborArtifact(
    val digest: String,
    val mediaType: String,
    val tags: List<String>,
    /** ISO-8601 (예: 2026-11-23T13:14:38.642Z) */
    val pushTime: String,
    val size: Long,
    /** accessory 종류 (예: signature.cosign) */
    val accessoryTypes: List<String>,
    val vulnerabilities: HarborVulnerabilities?,
)

data class HarborArtifactPage(
    val items: List<HarborArtifact>,
    val hasNext: Boolean,
)

data class HarborVulnerabilities(
    val status: String,
    val severity: String,
    val critical: Int,
    val high: Int,
    val medium: Int,
    val low: Int,
    val total: Int,
)

/** 프로젝트 메타데이터 키 (Harbor v2.16.0, 값은 문자열 "true"·"false") */
object HarborMetadata {
    /** push 때 취약점 스캔 (ADR 0029) */
    const val AUTO_SCAN = "auto_scan"
}
