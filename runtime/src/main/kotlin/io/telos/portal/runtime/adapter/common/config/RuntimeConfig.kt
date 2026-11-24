package io.telos.portal.runtime.adapter.common.config

import io.telos.portal.common.kubernetes.ClusterReader
import io.telos.portal.runtime.RuntimeEnabled
import org.springframework.boot.context.properties.ConfigurationProperties
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

/** 대상 클러스터 조회 클라이언트 (5-5 P5d). 클러스터(CLUSTER_ID)마다 kubeconfig 의 컨텍스트 하나다 */
@Configuration(proxyBeanMethods = false)
@RuntimeEnabled
@EnableConfigurationProperties(RuntimeProperties::class)
class RuntimeConfig {
    @Bean(destroyMethod = "close")
    fun runtimeClusters(props: RuntimeProperties) =
        RuntimeClusters(props.clusters.mapValues { (_, context) -> ClusterReader.fromKubeconfig(props.kubeconfig, context) })
}

/**
 * kubeconfig 는 포털 런타임 조회 SA 토큰으로 만든 전용 파일이다(로컬 개발은 make portal-dev, 0600). 비밀값이라 설정 파일에 두지 않는다.
 * clusters 는 CLUSTER_ID → 컨텍스트 이름 (인벤토리와 같게)
 */
@ConfigurationProperties("telos.portal.runtime")
data class RuntimeProperties(
    val kubeconfig: String,
    val clusters: Map<String, String> = emptyMap(),
)

/** CLUSTER_ID → 조회 클라이언트 (같은 타입 여러 개는 감싸는 클래스로 둔다, CLAUDE.md §3-1) */
class RuntimeClusters(
    private val readers: Map<String, ClusterReader>,
) : AutoCloseable {
    operator fun get(clusterId: String): ClusterReader? = readers[clusterId]

    override fun close() = readers.values.forEach { it.close() }
}
