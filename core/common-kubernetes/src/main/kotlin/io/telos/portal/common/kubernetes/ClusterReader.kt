package io.telos.portal.common.kubernetes

import io.fabric8.kubernetes.api.model.ContainerStatus
import io.fabric8.kubernetes.api.model.OwnerReference
import io.fabric8.kubernetes.api.model.Pod
import io.fabric8.kubernetes.api.model.PodTemplateSpec
import io.fabric8.kubernetes.api.model.Quantity
import io.fabric8.kubernetes.client.Config
import io.fabric8.kubernetes.client.KubernetesClient
import io.fabric8.kubernetes.client.KubernetesClientBuilder
import io.fabric8.kubernetes.client.KubernetesClientException
import io.fabric8.kubernetes.client.dsl.base.ResourceDefinitionContext
import java.io.File
import java.math.BigDecimal
import java.nio.file.Path
import java.time.Instant

/**
 * 클러스터 하나의 조회 전용 클라이언트 (포털 런타임 조회 SA telos-portal/telos-portal-runtime, design.md §3.13.6).
 * 그 SA 는 팀 앱 네임스페이스의 pods, pods/log, events, deployments, replicasets 를 읽는다(점진 배포 쿼터 확인의 resourcequotas,
 * argoproj.io rollouts 는 telos-platform 이 따로 더한다, ADR 0035). 쓰기 메서드를 두지 않는다.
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
            val controller = controllerOwner(r.metadata.ownerReferences)
            KubeReplicaSet(
                name = r.metadata.name,
                owner = controller?.name,
                ownerKind = controller?.kind,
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

    /** 컨트롤러 소유자(controller == true)를 우선하고 없으면 첫 소유자. 컨트롤러가 아닌 소유자가 앞에 올 수 있다 */
    private fun controllerOwner(refs: List<OwnerReference>?): OwnerReference? =
        refs.orEmpty().let { l ->
            l.firstOrNull { it.controller == true } ?: l.firstOrNull()
        }

    /**
     * 이름이 name 인 ReplicaSet 의 첫 컨테이너 이미지 (점진 배포 안정 버전 이미지, 계획 portal-progressive-delivery-fixes L3).
     * 목록이 아니라 이름으로 하나만 읽는다(replicasets get). ReplicaSet 이 없거나 컨테이너가 없으면 null
     */
    fun replicaSetImage(
        namespace: String,
        name: String,
    ): String? =
        client
            .apps()
            .replicaSets()
            .inNamespace(namespace)
            .withName(name)
            .get()
            ?.spec
            ?.template
            ?.spec
            ?.containers
            ?.firstOrNull()
            ?.image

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

    /** 네임스페이스의 ResourceQuota 전부(hard·used 를 수로). 없으면 빈 목록 */
    fun resourceQuotas(namespace: String): List<KubeResourceQuota> =
        client
            .resourceQuotas()
            .inNamespace(namespace)
            .list()
            .items
            .map { q ->
                KubeResourceQuota(
                    name = q.metadata.name,
                    hard =
                        q.status
                            ?.hard
                            .orEmpty()
                            .mapValues { (_, v) -> Quantity.getAmountInBytes(v) },
                    used =
                        q.status
                            ?.used
                            .orEmpty()
                            .mapValues { (_, v) -> Quantity.getAmountInBytes(v) },
                )
            }

    /**
     * 이름이 name 인 Deployment, 없으면 Argo Rollouts Rollout 의 지금 레플리카 수(status.replicas, 없으면 spec.replicas. HPA 가 바꾼 값이다)와
     * Pod 하나의 requests·limits 합(컨테이너 합). 둘 다 없으면 null
     */
    fun workload(
        namespace: String,
        name: String,
    ): KubeWorkload? {
        client
            .apps()
            .deployments()
            .inNamespace(namespace)
            .withName(name)
            .get()
            ?.let { d -> return footprint(DEPLOYMENT, d.status?.replicas ?: d.spec?.replicas ?: 0, d.spec?.template) }
        val rollout =
            client
                .genericKubernetesResources(ROLLOUTS)
                .inNamespace(namespace)
                .withName(name)
                .get() ?: return null
        val props = rollout.additionalProperties
        val replicas =
            ((props["status"] as? Map<*, *>)?.get("replicas") as? Number ?: (props["spec"] as? Map<*, *>)?.get("replicas") as? Number)
                ?.toInt() ?: 0
        val template =
            client.kubernetesSerialization.convertValue(
                (props["spec"] as? Map<*, *>)?.get("template"),
                PodTemplateSpec::class.java,
            )
        return footprint(ROLLOUT, replicas, template)
    }

    private fun footprint(
        kind: String,
        replicas: Int,
        template: PodTemplateSpec?,
    ): KubeWorkload {
        val resources =
            template
                ?.spec
                ?.containers
                .orEmpty()
                .map { it.resources }
        val requests = resources.map { it?.requests.orEmpty() }
        val limits = resources.map { it?.limits.orEmpty() }

        fun sum(
            values: List<Map<String, Quantity>>,
            key: String,
        ) = values.fold(BigDecimal.ZERO) { acc, r -> acc + (r[key]?.let(Quantity::getAmountInBytes) ?: BigDecimal.ZERO) }
        return KubeWorkload(kind, replicas, sum(requests, CPU), sum(requests, MEMORY), sum(limits, CPU), sum(limits, MEMORY))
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
        private const val DEPLOYMENT = "Deployment"
        private const val ROLLOUT = "Rollout"

        /** 탐색(discovery) 호출 없이 고정한다. 조회 SA 에 API 탐색 권한을 넓히지 않는다 */
        private val ROLLOUTS: ResourceDefinitionContext =
            ResourceDefinitionContext
                .Builder()
                .withGroup("argoproj.io")
                .withVersion("v1alpha1")
                .withKind(ROLLOUT)
                .withPlural("rollouts")
                .withNamespaced(true)
                .build()
        private const val CPU = "cpu"
        private const val MEMORY = "memory"

        fun fromKubeconfig(
            path: String,
            context: String,
        ): ClusterReader = ClusterReader(KubernetesClientBuilder().withConfig(Config.fromKubeconfig(context, File(path))).build())

        /**
         * 포털이 도는 클러스터 자신(Management)을 Pod 의 서비스 계정으로 읽는다 (계획 portal-observe-mgmt-delivery A3).
         * Pod 밖이거나 SA 토큰·CA 가 없으면 IllegalStateException 이다(InClusterConfig)
         */
        fun inCluster(
            env: Map<String, String> = System.getenv(),
            serviceAccountDir: Path = InClusterConfig.defaultDir,
        ): ClusterReader = ClusterReader(KubernetesClientBuilder().withConfig(InClusterConfig.build(env, serviceAccountDir)).build())
    }
}
