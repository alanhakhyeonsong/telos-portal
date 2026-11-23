package io.telos.portal.provisioner.application.port.outbound

/** deploy key 용 SSH 키 (ADR 0022). 넘겨받기는 기존 개인키에서 공개키를 얻고, 새 테넌트·앱은 새로 만든다. */
interface SshKeyOutPort {
    /** OpenSSH 개인키에서 "<종류> <base64>" 공개키 */
    fun publicKeyOf(privateKey: String): String

    fun generate(comment: String): SshKeyPair
}

/** privateKey 는 toString 에 나오지 않는다 */
class SshKeyPair(
    val privateKey: String,
    val publicKey: String,
) {
    override fun toString(): String = "SshKeyPair(publicKey=$publicKey, privateKey=<REDACTED>)"
}
