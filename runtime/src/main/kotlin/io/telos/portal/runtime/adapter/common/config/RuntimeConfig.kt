package io.telos.portal.runtime.adapter.common.config

import io.telos.portal.common.kubernetes.ClusterReader
import io.telos.portal.runtime.RuntimeEnabled
import org.slf4j.LoggerFactory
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
        RuntimeClusters(
            props.clusters
                .mapNotNull { (id, context) -> reader(id, context, props.kubeconfig)?.let { id to it } }
                .toMap(),
        )

    /**
     * in-cluster 를 만들 수 없으면(SA 토큰 미마운트 등) 그 클러스터만 빼고 기동한다. 런타임 조회 하나 때문에 포털 전체가 멈추지 않게 한다.
     * 빠진 클러스터 요청은 ENVIRONMENT_NOT_FOUND 다. 원인은 기동 로그에 남긴다 (배포 순서: Role, values 의 automountToken, 이미지)
     */
    private fun reader(
        id: String,
        context: String,
        kubeconfig: String,
    ): ClusterReader? {
        if (context != IN_CLUSTER) return ClusterReader.fromKubeconfig(kubeconfig, context)
        return try {
            ClusterReader.inCluster()
        } catch (e: IllegalStateException) {
            log.error("런타임 조회 클러스터를 뺀다 cluster={} reason={}", id, e.message)
            null
        }
    }

    private companion object {
        val log = LoggerFactory.getLogger(RuntimeConfig::class.java)

        /** 포털이 도는 클러스터 자신(Management)은 kubeconfig 대신 Pod 서비스 계정으로 읽는다 */
        const val IN_CLUSTER = "in-cluster"
    }
}

/**
 * kubeconfig 는 포털 런타임 조회 SA 토큰으로 만든 전용 파일이다(로컬 개발은 make portal-dev, 0600). 비밀값이라 설정 파일에 두지 않는다.
 * clusters 는 CLUSTER_ID → 컨텍스트 이름 (인벤토리와 같게). 값이 in-cluster 면 그 클러스터는 Pod 서비스 계정으로 읽는다
 * (Management 배포의 mgmt 조회, 권한은 telos-gitops clusters/<id>/portal 의 platform 앱 네임스페이스 Role). 로컬 개발 프로필에는 두지 않는다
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
