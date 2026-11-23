package io.telos.portal.provisioner.adapter.crypto.jdkOut

import io.telos.portal.provisioner.ProvisionerEnabled
import io.telos.portal.provisioner.application.port.outbound.crypto.SshKeyOutPort
import io.telos.portal.provisioner.application.port.outbound.crypto.SshKeyPair
import org.springframework.stereotype.Component
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.security.KeyPairGenerator
import java.security.SecureRandom
import java.util.Base64

/**
 * Ed25519 SSH 키 (JDK). 개인키는 OpenSSH 형식(openssh-key-v1, 암호 없음)이다. ssh-keygen -t ed25519 -N "" 과 같은 모양이고
 * Argo CD·Jenkins 가 그대로 읽는다. 공개키 추출은 키 종류와 무관하게 헤더의 공개키 블롭을 읽는다.
 */
@Component
@ProvisionerEnabled
class JdkSshKeyAdapter : SshKeyOutPort {
    private val random = SecureRandom()

    override fun publicKeyOf(privateKey: String): String {
        val blob = decode(privateKey)
        DataInputStream(blob.inputStream()).use { input ->
            val magic = ByteArray(MAGIC.size).also { input.readFully(it) }
            require(magic.contentEquals(MAGIC)) { "OpenSSH 개인키 형식이 아니다" }
            repeat(HEADER_STRINGS) { readString(input) } // cipher, kdf, kdf 옵션
            require(input.readInt() == 1) { "키가 하나인 파일만 받는다" }
            val publicBlob = readString(input)
            val type = String(readString(DataInputStream(publicBlob.inputStream())))
            return "$type ${Base64.getEncoder().encodeToString(publicBlob)}"
        }
    }

    override fun generate(comment: String): SshKeyPair {
        val pair = KeyPairGenerator.getInstance("Ed25519").generateKeyPair()
        val pub =
            pair.public.encoded
                .takeLast(KEY_BYTES)
                .toByteArray()
        val seed =
            pair.private.encoded
                .takeLast(KEY_BYTES)
                .toByteArray()
        val publicBlob =
            bytes {
                writeString(TYPE.toByteArray())
                writeString(pub)
            }
        val check = random.nextInt()
        val privateSection =
            bytes {
                writeInt(check)
                writeInt(check)
                writeString(TYPE.toByteArray())
                writeString(pub)
                writeString(seed + pub)
                writeString(comment.toByteArray())
                var pad = 1
                while (size() % BLOCK != 0) writeByte(pad++)
            }
        val body =
            bytes {
                write(MAGIC)
                writeString("none".toByteArray())
                writeString("none".toByteArray())
                writeString(ByteArray(0))
                writeInt(1)
                writeString(publicBlob)
                writeString(privateSection)
            }
        val pem =
            buildString {
                append(BEGIN).append('\n')
                Base64
                    .getEncoder()
                    .encodeToString(body)
                    .chunked(LINE)
                    .forEach { append(it).append('\n') }
                append(END).append('\n')
            }
        return SshKeyPair(pem, "$TYPE ${Base64.getEncoder().encodeToString(publicBlob)}")
    }

    private companion object {
        const val TYPE = "ssh-ed25519"
        const val BEGIN = "-----BEGIN OPENSSH PRIVATE KEY-----"
        const val END = "-----END OPENSSH PRIVATE KEY-----"
        const val KEY_BYTES = 32
        const val BLOCK = 8
        const val LINE = 70
        const val HEADER_STRINGS = 3
        val MAGIC = "openssh-key-v1\u0000".toByteArray()

        fun decode(pem: String): ByteArray {
            require(pem.contains(BEGIN)) { "OpenSSH 개인키 형식이 아니다" }
            return Base64.getMimeDecoder().decode(pem.lines().filterNot { it.startsWith("-----") }.joinToString(""))
        }

        fun readString(input: DataInputStream): ByteArray = ByteArray(input.readInt()).also { input.readFully(it) }

        fun DataOutputStream.writeString(value: ByteArray) {
            writeInt(value.size)
            write(value)
        }

        fun bytes(block: DataOutputStream.() -> Unit): ByteArray {
            val out = ByteArrayOutputStream()
            DataOutputStream(out).use(block)
            return out.toByteArray()
        }
    }
}
