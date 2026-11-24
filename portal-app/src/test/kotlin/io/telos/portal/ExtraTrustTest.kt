package io.telos.portal

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.security.KeyStore
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import javax.net.ssl.TrustManagerFactory

/** 사설 CA 신뢰: JDK 기본 신뢰 앵커를 유지하고 PEM 인증서를 더한다 */
class ExtraTrustTest {
    @TempDir
    lateinit var tmp: File

    @Test
    fun `변수가 없으면 아무것도 하지 않는다`() {
        ExtraTrust.install(emptyMap(), tmp).shouldBeNull()
    }

    @Test
    fun `JDK 기본 앵커와 PEM 인증서를 합친 신뢰 저장소를 만든다`() {
        val saved =
            listOf("javax.net.ssl.trustStore", "javax.net.ssl.trustStoreType", "javax.net.ssl.trustStorePassword").associateWith {
                System.getProperty(it)
            }
        // JDK 기본 앵커 하나를 PEM 으로 꺼내 "사설 CA" 로 쓴다 (시험용 인증서를 따로 두지 않는다)
        val anchor =
            TrustManagerFactory
                .getInstance(TrustManagerFactory.getDefaultAlgorithm())
                .apply { init(null as KeyStore?) }
                .trustManagers
                .filterIsInstance<javax.net.ssl.X509TrustManager>()
                .first()
                .acceptedIssuers
                .first()
        val pem = File(tmp, "ca.crt")
        pem.writeText(
            "-----BEGIN CERTIFICATE-----\n" +
                java.util.Base64
                    .getMimeEncoder(64, "\n".toByteArray())
                    .encodeToString(anchor.encoded) + "\n-----END CERTIFICATE-----\n",
        )
        try {
            val out = ExtraTrust.install(mapOf("TELOS_EXTRA_CA_FILE" to pem.path), tmp)
            out shouldNotBe null
            val store = KeyStore.getInstance("PKCS12").apply { out!!.inputStream().use { load(it, "changeit".toCharArray()) } }
            (store.size() > 1) shouldBe true
            val extra = store.getCertificate("telos-extra-0") as X509Certificate
            extra shouldBe CertificateFactory.getInstance("X.509").generateCertificate(pem.inputStream())
            System.getProperty("javax.net.ssl.trustStore") shouldBe out!!.absolutePath
        } finally {
            saved.forEach { (k, v) -> if (v == null) System.clearProperty(k) else System.setProperty(k, v) }
        }
    }

    @Test
    fun `파일이 없거나 인증서가 없으면 기동을 멈춘다`() {
        shouldThrow<IllegalArgumentException> { ExtraTrust.install(mapOf("TELOS_EXTRA_CA_FILE" to "/nope"), tmp) }
        val empty = File(tmp, "empty.pem").apply { writeText("") }
        shouldThrow<Exception> { ExtraTrust.install(mapOf("TELOS_EXTRA_CA_FILE" to empty.path), tmp) }
    }
}
