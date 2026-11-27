package io.telos.portal.common.kubernetes

import io.fabric8.kubernetes.api.model.ContainerStatus
import io.fabric8.kubernetes.api.model.Pod
import io.fabric8.kubernetes.client.Config
import io.fabric8.kubernetes.client.ConfigBuilder
import io.fabric8.kubernetes.client.KubernetesClient
import io.fabric8.kubernetes.client.KubernetesClientBuilder
import io.fabric8.kubernetes.client.KubernetesClientException
import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.time.Instant

/**
 * 클러스터 하나의 조회 전용 클라이언트 (포털 런타임 조회 SA telos-portal/telos-portal-runtime, design.md §3.13.6).
 * 그 SA 는 팀 앱 네임스페이스의 pods, pods/log, events, deployments, replicasets 만 읽는다. 쓰기 메서드를 두지 않는다.
 * fabric8 타입을 밖으로 내보내지 않고 화면에 필요한 값만 담은 모델로 바꾼다
 */
class ClusterReader(
    private val client: KubernetesClient,
) : AutoCloseable {
    fun pods(namespace: String): List<KubePod> =
        client
            .pods()
            .inNamespace(namespace)
            .list()
            .items
            .map(::toPod)

    fun deployments(namespace: String): List<KubeDeployment> =
        client.apps().deployments().inNamespace(namespace).list().items.map { d ->
            KubeDeployment(
                name = d.metadata.name,
                replicas = d.spec?.replicas ?: 0,
                readyReplicas = d.status?.readyReplicas ?: 0,
                updatedReplicas = d.status?.updatedReplicas ?: 0,
                availableReplicas = d.status?.availableReplicas ?: 0,
                images =
                    d.spec
                        ?.template
                        ?.spec
                        ?.containers
                        .orEmpty()
                        .map { it.image },
                revision = d.metadata.annotations?.get(REVISION),
                conditions =
                    d.status
                        ?.conditions
                        .orEmpty()
                        .map { KubeCondition(it.type, it.status, it.reason, it.message) },
            )
        }

    fun replicaSets(namespace: String): List<KubeReplicaSet> =
        client.apps().replicaSets().inNamespace(namespace).list().items.map { r ->
            KubeReplicaSet(
                name = r.metadata.name,
                owner =
                    r.metadata.ownerReferences
                        .orEmpty()
                        .firstOrNull()
                        ?.name,
                revision = r.metadata.annotations?.get(REVISION),
                replicas = r.spec?.replicas ?: 0,
                readyReplicas = r.status?.readyReplicas ?: 0,
                images =
                    r.spec
                        ?.template
                        ?.spec
                        ?.containers
                        .orEmpty()
                        .map { it.image },
                createdAt = r.metadata.creationTimestamp?.let(::instant),
            )
        }

    /** core/v1 이벤트. 최근 것부터 */
    fun events(namespace: String): List<KubeEvent> =
        client
            .v1()
            .events()
            .inNamespace(namespace)
            .list()
            .items
            .map { e ->
                KubeEvent(
                    type = e.type,
                    reason = e.reason,
                    message = e.message,
                    objectKind = e.involvedObject?.kind,
                    objectName = e.involvedObject?.name,
                    count = e.count ?: 1,
                    lastSeen = (e.lastTimestamp ?: e.eventTime?.time ?: e.metadata.creationTimestamp)?.let(::instant),
                )
            }.sortedByDescending { it.lastSeen }

    /**
     * Pod 로그를 연다(follow 면 계속 이어진다). Pod 가 없으면 null. 줄 수·바이트 상한은 API 서버에 그대로 넘긴다.
     * 받은 쪽이 다 읽거나 그만 읽으면 닫아야 한다
     */
    fun openLog(
        namespace: String,
        pod: String,
        container: String?,
        tailLines: Int,
        limitBytes: Int,
        follow: Boolean,
    ): KubeLogStream? {
        val resource = client.pods().inNamespace(namespace).withName(pod)
        if (resource.get() == null) return null
        val loggable = (if (container != null) resource.inContainer(container) else resource).limitBytes(limitBytes).tailingLines(tailLines)
        return try {
            if (follow) {
                val watch = loggable.watchLog()
                KubeLogStream(watch.output) { watch.close() }
            } else {
                val text = loggable.log
                val input = text.byteInputStream()
                KubeLogStream(input) { input.close() }
            }
        } catch (e: KubernetesClientException) {
            if (e.code == NOT_FOUND) null else throw e
        }
    }

    private fun toPod(p: Pod): KubePod {
        val statuses = p.status?.containerStatuses.orEmpty()
        return KubePod(
            name = p.metadata.name,
            phase = p.status?.phase,
            node = p.spec?.nodeName,
            startedAt = p.status?.startTime?.let(::instant),
            owner =
                p.metadata.ownerReferences
                    .orEmpty()
                    .firstOrNull()
                    ?.name,
            containers = statuses.map(::toContainer),
            ready = statuses.isNotEmpty() && statuses.all { it.ready == true },
            restarts = statuses.sumOf { it.restartCount ?: 0 },
        )
    }

    private fun toContainer(c: ContainerStatus) =
        KubeContainer(
            name = c.name,
            image = c.image,
            ready = c.ready == true,
            restartCount = c.restartCount ?: 0,
            state =
                when {
                    c.state?.running != null -> "running"
                    c.state?.waiting != null -> "waiting"
                    c.state?.terminated != null -> "terminated"
                    else -> "unknown"
                },
            reason = c.state?.waiting?.reason ?: c.state?.terminated?.reason ?: c.lastState?.terminated?.reason,
        )

    private fun instant(text: String): Instant? =
        try {
            Instant.parse(text)
        } catch (_: java.time.format.DateTimeParseException) {
            null
        }

    override fun close() = client.close()

    companion object {
        private const val REVISION = "deployment.kubernetes.io/revision"
        private const val NOT_FOUND = 404

        fun fromKubeconfig(
            path: String,
            context: String,
        ): ClusterReader = ClusterReader(KubernetesClientBuilder().withConfig(Config.fromKubeconfig(context, File(path))).build())

        /**
         * 포털이 도는 클러스터 자신(Management)을 Pod 의 서비스 계정으로 읽는다 (계획 portal-observe-mgmt-delivery A3).
         * 자동 설정(Config.autoConfigure)을 쓰지 않는다. 그 경로는 SA 토큰이 없으면 ~/.kube/config 로 넘어가 운영자 Mac 에서
         * 엉뚱한 클러스터에 닿을 수 있다. KUBERNETES_SERVICE_HOST 와 SA 토큰·CA 파일이 없으면 IllegalStateException 으로 기동을 멈춘다.
         * 토큰은 요청마다 파일에서 다시 읽는다(kubelet 이 projected 토큰을 회전한다)
         */
        fun inCluster(
            env: Map<String, String> = System.getenv(),
            serviceAccountDir: Path = Paths.get(SERVICE_ACCOUNT_DIR),
        ): ClusterReader {
            val host = env[SERVICE_HOST]
            check(!host.isNullOrBlank()) { "in-cluster 조회는 Pod 안에서만 쓴다 ($SERVICE_HOST 없음)" }
            val port = env[SERVICE_PORT]?.takeIf { it.isNotBlank() } ?: DEFAULT_PORT
            val token = serviceAccountDir.resolve("token")
            val ca = serviceAccountDir.resolve("ca.crt")
            check(Files.isReadable(token) && Files.isReadable(ca)) {
                "서비스 계정 토큰이 마운트되지 않았다 ($serviceAccountDir, 차트 serviceAccount.automountToken)"
            }
            val config =
                ConfigBuilder(Config.empty())
                    .withMasterUrl("https://$host:$port")
                    .withCaCertFile(ca.toString())
                    .withOauthTokenProvider { Files.readString(token).trim() }
                    .build()
            return ClusterReader(KubernetesClientBuilder().withConfig(config).build())
        }

        private const val SERVICE_ACCOUNT_DIR = "/var/run/secrets/kubernetes.io/serviceaccount"
        private const val SERVICE_HOST = "KUBERNETES_SERVICE_HOST"
        private const val SERVICE_PORT = "KUBERNETES_SERVICE_PORT"
        private const val DEFAULT_PORT = "443"
    }
}
