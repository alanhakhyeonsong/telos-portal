package io.telos.portal.provisioner.application.port.outbound

/** 소스·GitOps 저장소 벤더 API (ADR 0018, 0022). 1차 구현은 GitHub App. */
interface ScmVendorOutPort {
    /** 프로비저너 App 이 이 저장소에 설치돼 있으면 설치 정보, 아니면 null (SCM_APP_NOT_INSTALLED) */
    fun findInstallation(repo: ScmRepository): ScmInstallation?

    fun isBranchProtected(
        repo: ScmRepository,
        branch: String,
    ): Boolean

    fun listDeployKeys(repo: ScmRepository): List<DeployKey>

    fun addDeployKey(
        repo: ScmRepository,
        key: NewDeployKey,
    ): DeployKey
}

data class ScmRepository(
    val owner: String,
    val name: String,
) {
    companion object {
        private val SSH = Regex("^git@[^:]+:([^/]+)/([^/]+?)(\\.git)?$")
        private val HTTPS = Regex("^https://[^/]+/([^/]+)/([^/]+?)(\\.git)?/?$")

        /** git@host:owner/name(.git) 또는 https://host/owner/name(.git) */
        fun fromUrl(url: String): ScmRepository {
            val m = SSH.matchEntire(url) ?: HTTPS.matchEntire(url) ?: throw IllegalArgumentException("저장소 주소 형식이 아니다: $url")
            return ScmRepository(m.groupValues[1], m.groupValues[2])
        }
    }
}

data class ScmInstallation(
    val id: Long,
)

data class DeployKey(
    val id: Long,
    val title: String,
    /** "ssh-ed25519 AAAA..." 처럼 종류와 본문. 주석은 벤더가 지운다 */
    val publicKey: String,
    val readOnly: Boolean,
)

data class NewDeployKey(
    val title: String,
    val publicKey: String,
    val readOnly: Boolean,
)
