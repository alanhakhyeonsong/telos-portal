package io.telos.portal.provisioner.application.port.outbound.scm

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
