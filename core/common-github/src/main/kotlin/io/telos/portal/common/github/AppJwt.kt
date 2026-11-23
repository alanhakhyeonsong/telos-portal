package io.telos.portal.common.github

import java.security.KeyFactory
import java.security.PrivateKey
import java.security.Signature
import java.security.spec.PKCS8EncodedKeySpec
import java.time.Clock
import java.util.Base64

/**
 * GitHub App JWT (RS256). iat 는 시계 오차를 위해 60초 앞, exp 는 9분 뒤 (GitHub 상한 10분).
 * 개인키는 PKCS#1(BEGIN RSA PRIVATE KEY, GitHub 가 내려주는 형식)과 PKCS#8 을 모두 받는다.
 */
class AppJwt(
    private val appId: String,
    privateKeyPem: String,
    private val clock: Clock = Clock.systemUTC(),
) {
    private val key: PrivateKey = parsePrivateKey(privateKeyPem)

    fun create(): String {
        val now = clock.instant().epochSecond
        val header = b64("""{"alg":"RS256","typ":"JWT"}""".toByteArray())
        val payload = b64("""{"iat":${now - IAT_SKEW_SECONDS},"exp":${now + EXP_SECONDS},"iss":"$appId"}""".toByteArray())
        val signer = Signature.getInstance("SHA256withRSA")
        signer.initSign(key)
        signer.update("$header.$payload".toByteArray())
        return "$header.$payload.${b64(signer.sign())}"
    }

    override fun toString(): String = "AppJwt(appId=$appId, key=<REDACTED>)"

    companion object {
        private const val IAT_SKEW_SECONDS = 60
        private const val EXP_SECONDS = 540
        private val URL = Base64.getUrlEncoder().withoutPadding()

        private fun b64(bytes: ByteArray): String = URL.encodeToString(bytes)

        fun parsePrivateKey(pem: String): PrivateKey {
            val pkcs1 = pem.contains("BEGIN RSA PRIVATE KEY")
            val der =
                Base64.getMimeDecoder().decode(
                    pem.lines().filterNot { it.startsWith("-----") }.joinToString(""),
                )
            val pkcs8 = if (pkcs1) wrapPkcs1(der) else der
            return KeyFactory.getInstance("RSA").generatePrivate(PKCS8EncodedKeySpec(pkcs8))
        }

        /** PKCS#1 RSAPrivateKey 를 PKCS#8 PrivateKeyInfo 로 감싼다 (version 0, rsaEncryption, OCTET STRING) */
        private fun wrapPkcs1(pkcs1: ByteArray): ByteArray {
            val algorithm =
                byteArrayOf(
                    0x30,
                    0x0d,
                    0x06,
                    0x09,
                    0x2a,
                    0x86.toByte(),
                    0x48,
                    0x86.toByte(),
                    0xf7.toByte(),
                    0x0d,
                    0x01,
                    0x01,
                    0x01,
                    0x05,
                    0x00,
                )
            val version = byteArrayOf(0x02, 0x01, 0x00)
            val octet = byteArrayOf(0x04) + derLength(pkcs1.size) + pkcs1
            val body = version + algorithm + octet
            return byteArrayOf(0x30) + derLength(body.size) + body
        }

        private fun derLength(length: Int): ByteArray =
            when {
                length < 0x80 -> byteArrayOf(length.toByte())
                length <= 0xff -> byteArrayOf(0x81.toByte(), length.toByte())
                length <= 0xffff -> byteArrayOf(0x82.toByte(), (length shr 8).toByte(), length.toByte())
                else -> byteArrayOf(0x83.toByte(), (length shr 16).toByte(), (length shr 8).toByte(), length.toByte())
            }
    }
}
