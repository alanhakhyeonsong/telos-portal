package io.telos.portal.provisioner.adapter.cluster.kubernetesOut

import io.telos.portal.common.kubernetes.ClusterClient
import java.time.Clock
import java.time.Duration
import java.time.Instant

/**
 * CLUSTER_ID → 클러스터 클라이언트. Map 을 그대로 빈으로 두면 Spring 이 같은 타입 빈 전체를 이름 맵으로 주입하므로 감싼다.
 * 조립 설정(ProvisionerToolsConfig)이 만든다. 로컬 실행은 프로비저너 kubeconfig 파일의 고정 클라이언트이고,
 * 클러스터 안 실행은 Management 가 Pod SA(고정), 대상 클러스터가 OpenBao KV 의 kubeconfig(다시 읽기)다
 */
class ClusterClients(
    private val entries: Map<String, () -> ClusterClient>,
) : AutoCloseable {
    /** 설정에 있는 CLUSTER_ID 의 클라이언트. 없으면 null (인벤토리 밖 클러스터) */
    fun client(cluster: String): ClusterClient? = entries[cluster]?.invoke()

    val clusters: Set<String>
        get() = entries.keys

    private val closers = mutableListOf<() -> Unit>()

    override fun close() = closers.forEach { it() }

    companion object {
        /** 고정 클라이언트 (로컬 kubeconfig 파일, in-cluster) */
        fun fixed(clients: Map<String, ClusterClient>): ClusterClients =
            ClusterClients(clients.mapValues { (_, c) -> { c } }).also { cc -> cc.closers += clients.values.map { c -> { c.close() } } }

        /**
         * 고정 클라이언트와 kubeconfig 를 다시 읽는 클라이언트를 함께. 다시 읽는 쪽은 interval 이 지난 뒤 처음 쓸 때 본문을 다시 읽고
         * 본문이 바뀌었을 때만 새로 만든다(Ansible configure 가 20일마다 토큰을 회전한다, 계획 provisioner-in-cluster PI-D3)
         */
        fun of(
            fixed: Map<String, ClusterClient>,
            reloading: Map<String, Reloading>,
        ): ClusterClients {
            val entries = fixed.mapValues { (_, c) -> { c } } + reloading.mapValues { (_, r) -> { r.current() } }
            return ClusterClients(entries).also { cc ->
                cc.closers += fixed.values.map { c -> { c.close() } }
                cc.closers += reloading.values.map { r -> { r.close() } }
            }
        }
    }

    /** kubeconfig 본문을 읽어 만든 클라이언트. 첫 읽기는 만들 때 한다(없으면 기동 실패) */
    class Reloading(
        private val read: () -> String,
        private val build: (String) -> ClusterClient,
        private val interval: Duration,
        private val clock: Clock = Clock.systemUTC(),
    ) : AutoCloseable {
        private var text: String = read()
        private var client: ClusterClient = build(text)
        private var checkedAt: Instant = clock.instant()

        @Synchronized
        fun current(): ClusterClient {
            val now = clock.instant()
            if (now.isBefore(checkedAt.plus(interval))) return client
            checkedAt = now
            val latest = read()
            if (latest != text) {
                // 앞 클라이언트는 닫지 않는다. 진행 중인 요청이 있을 수 있고 회전은 20일에 한 번이다
                client = build(latest)
                text = latest
            }
            return client
        }

        @Synchronized
        override fun close() = client.close()
    }
}
