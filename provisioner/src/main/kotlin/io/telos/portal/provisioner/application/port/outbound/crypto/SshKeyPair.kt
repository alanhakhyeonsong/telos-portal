package io.telos.portal.provisioner.application.port.outbound.crypto

/** privateKey 는 toString 에 나오지 않는다 */
class SshKeyPair(
    val privateKey: String,
    val publicKey: String,
) {
    override fun toString(): String = "SshKeyPair(publicKey=$publicKey, privateKey=<REDACTED>)"
}
