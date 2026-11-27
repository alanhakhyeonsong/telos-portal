package io.telos.portal.common.kubernetes

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.string.shouldContain
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path

/**
 * in-cluster 조회는 Pod 안(KUBERNETES_SERVICE_HOST, SA 토큰·CA 파일)에서만 만든다.
 * 운영자 Mac 에서 실수로 켜도 ~/.kube/config 로 넘어가지 않고 기동이 멈춰야 한다. 실제 조회는 Management 배포에서 실측한다
 */
class ClusterReaderInClusterTest {
    @TempDir
    lateinit var dir: Path

    @Test
    fun `Pod 밖(KUBERNETES_SERVICE_HOST 없음)이면 만들지 않는다`() {
        shouldThrow<IllegalStateException> { ClusterReader.inCluster(emptyMap(), dir) }.message shouldContain "KUBERNETES_SERVICE_HOST"
    }

    @Test
    fun `서비스 계정 토큰이 마운트되지 않았으면 만들지 않는다`() {
        Files.writeString(dir.resolve("ca.crt"), "x")
        shouldThrow<IllegalStateException> {
            ClusterReader.inCluster(mapOf("KUBERNETES_SERVICE_HOST" to "10.254.0.1"), dir)
        }.message shouldContain "automountToken"
    }

    @Test
    fun `토큰만 있고 CA 가 없으면 만들지 않는다`() {
        Files.writeString(dir.resolve("token"), "t")
        shouldThrow<IllegalStateException> {
            ClusterReader.inCluster(mapOf("KUBERNETES_SERVICE_HOST" to "10.254.0.1"), dir)
        }.message shouldContain "automountToken"
    }
}
