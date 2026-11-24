package io.telos.portal.provisioner.application.port.outbound.crypto

/** deploy key 용 SSH 키 (ADR 0022). 넘겨받기는 기존 개인키에서 공개키를 얻고, 새 테넌트·앱은 새로 만든다. */
interface SshKeyOutPort {
    /** OpenSSH 개인키에서 "<종류> <base64>" 공개키 */
    fun publicKeyOf(privateKey: String): String

    /** 새 ed25519 키 쌍. 개인키는 호출자가 바로 비밀 저장소에 쓴다 */
    fun generate(comment: String): SshKeyPair
}
