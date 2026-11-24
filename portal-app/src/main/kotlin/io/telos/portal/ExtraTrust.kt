package io.telos.portal

import java.io.File
import java.security.KeyStore
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import javax.net.ssl.TrustManagerFactory

/**
 * 사설 CA 신뢰 (5-5 P7). Management 배포의 portal-api 는 프로필 CA 로 서명된 sso.<도메인>(Keycloak) 과 공개 CA 의 api.github.com 을 함께 부른다.
 * 이미지에 RUN 이 없고(여러 아키텍처) 루트 파일시스템이 읽기 전용이라 JDK cacerts 를 고칠 수 없다. 그래서 기동 맨 앞에서
 * JDK 기본 신뢰 저장소 + TELOS_EXTRA_CA_FILE(PEM, 여러 인증서 가능)을 합친 PKCS12 를 /tmp 에 쓰고 JVM 기본 신뢰 저장소로 지정한다.
 * 신뢰 저장소에는 공개 인증서만 있다. 변수가 없으면 아무것도 하지 않는다(로컬 개발은 실행 스크립트가 같은 일을 한다)
 */
internal object ExtraTrust {
    private const val ENV = "TELOS_EXTRA_CA_FILE"
    private const val STORE_PASSWORD = "changeit" // 공개 인증서만 담는 신뢰 저장소의 관례 값 (JDK cacerts 기본값과 같다)

    fun install(
        env: Map<String, String> = System.getenv(),
        tmpDir: File = File(System.getProperty("java.io.tmpdir")),
    ): File? {
        val pem = env[ENV]?.takeIf { it.isNotBlank() }?.let(::File) ?: return null
        require(pem.isFile) { "$ENV 파일이 없다: $pem" }
        val store = KeyStore.getInstance("PKCS12").apply { load(null, null) }
        defaultAnchors().forEachIndexed { i, cert -> store.setCertificateEntry("jdk-$i", cert) }
        val extra = pem.inputStream().use { CertificateFactory.getInstance("X.509").generateCertificates(it) }
        require(extra.isNotEmpty()) { "$ENV 에 인증서가 없다: $pem" }
        extra.forEachIndexed { i, cert -> store.setCertificateEntry("telos-extra-$i", cert) }
        val out = File(tmpDir, "telos-truststore.p12")
        out.outputStream().use { store.store(it, STORE_PASSWORD.toCharArray()) }
        System.setProperty("javax.net.ssl.trustStore", out.absolutePath)
        System.setProperty("javax.net.ssl.trustStoreType", "PKCS12")
        System.setProperty("javax.net.ssl.trustStorePassword", STORE_PASSWORD)
        return out
    }

    private fun defaultAnchors(): List<X509Certificate> {
        val tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply { init(null as KeyStore?) }
        return tmf.trustManagers
            .filterIsInstance<javax.net.ssl.X509TrustManager>()
            .flatMap { it.acceptedIssuers.toList() }
    }
}
