package io.telos.portal.common.kubernetes

import io.fabric8.kubernetes.client.Config
import io.fabric8.kubernetes.client.ConfigBuilder
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths

/**
 * Pod 안에서 자기 클러스터(Management)에 붙는 설정. 포털 런타임 조회(ClusterReader), 프로비저너(ClusterClient), 호출자 확인(TokenReviewer)이 같이 쓴다.
 * 자동 설정(Config.autoConfigure)을 쓰지 않는다. 그 경로는 SA 토큰이 없으면 ~/.kube/config 로 넘어가 운영자 Mac 에서
 * 엉뚱한 클러스터에 닿을 수 있다. KUBERNETES_SERVICE_HOST 와 SA 토큰·CA 파일이 없으면 IllegalStateException 으로 기동을 멈춘다.
 * 토큰은 요청마다 파일에서 다시 읽는다(kubelet 이 projected 토큰을 회전한다)
 */
internal object InClusterConfig {
    private const val SERVICE_ACCOUNT_DIR = "/var/run/secrets/kubernetes.io/serviceaccount"
    private const val SERVICE_HOST = "KUBERNETES_SERVICE_HOST"
    private const val SERVICE_PORT = "KUBERNETES_SERVICE_PORT"
    private const val DEFAULT_PORT = "443"

    val defaultDir: Path get() = Paths.get(SERVICE_ACCOUNT_DIR)

    fun build(
        env: Map<String, String>,
        serviceAccountDir: Path,
    ): Config {
        val host = env[SERVICE_HOST]
        check(!host.isNullOrBlank()) { "in-cluster 클라이언트는 Pod 안에서만 쓴다 ($SERVICE_HOST 없음)" }
        val port = env[SERVICE_PORT]?.takeIf { it.isNotBlank() } ?: DEFAULT_PORT
        val token = serviceAccountDir.resolve("token")
        val ca = serviceAccountDir.resolve("ca.crt")
        check(Files.isReadable(token) && Files.isReadable(ca)) {
            "서비스 계정 토큰이 마운트되지 않았다 ($serviceAccountDir, 차트 serviceAccount.automountToken)"
        }
        return ConfigBuilder(Config.empty())
            .withMasterUrl("https://$host:$port")
            .withCaCertFile(ca.toString())
            .withOauthTokenProvider { Files.readString(token).trim() }
            .build()
    }
}
