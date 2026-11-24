package io.telos.portal.runtime.adapter.cluster.kubernetesOut

import io.fabric8.kubernetes.client.KubernetesClientException
import io.telos.portal.common.kubernetes.ClusterReader
import io.telos.portal.runtime.RuntimeEnabled
import io.telos.portal.runtime.adapter.common.config.RuntimeClusters
import io.telos.portal.runtime.application.port.outbound.cluster.ConditionState
import io.telos.portal.runtime.application.port.outbound.cluster.ContainerState
import io.telos.portal.runtime.application.port.outbound.cluster.DeploymentState
import io.telos.portal.runtime.application.port.outbound.cluster.EventState
import io.telos.portal.runtime.application.port.outbound.cluster.LogOptions
import io.telos.portal.runtime.application.port.outbound.cluster.LogStream
import io.telos.portal.runtime.application.port.outbound.cluster.PodState
import io.telos.portal.runtime.application.port.outbound.cluster.ReplicaSetState
import io.telos.portal.runtime.application.port.outbound.cluster.RuntimeClusterOutPort
import io.telos.portal.runtime.application.port.outbound.cluster.RuntimeSnapshot
import io.telos.portal.runtime.domain.exception.EnvironmentNotFoundException
import io.telos.portal.runtime.domain.exception.ToolApiFailedException
import io.telos.portal.runtime.domain.model.ContainerName
import io.telos.portal.runtime.domain.model.EnvironmentId
import io.telos.portal.runtime.domain.model.PodName
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component

/**
 * 대상 클러스터 조회 (포털 런타임 조회 SA). 클러스터 API 오류는 역할 이름(target-cluster)과 상태만 알리고, 원문은 로그에도 남기지 않는다
 * (Kubernetes 오류 메시지에는 요청 내용이 섞일 수 있다). 클래스 이름과 상태만 남긴다
 */
@Component
@RuntimeEnabled
class KubernetesRuntimeAdapter(
    private val clusters: RuntimeClusters,
) : RuntimeClusterOutPort {
    override fun snapshot(
        environment: EnvironmentId,
        namespace: String,
    ): RuntimeSnapshot {
        val reader = reader(environment)
        return call {
            RuntimeSnapshot(
                deployments =
                    reader.deployments(namespace).map { d ->
                        DeploymentState(
                            d.name,
                            d.replicas,
                            d.readyReplicas,
                            d.updatedReplicas,
                            d.availableReplicas,
                            d.images,
                            d.revision,
                            d.conditions.map { ConditionState(it.type, it.status, it.reason, it.message) },
                        )
                    },
                replicaSets =
                    reader.replicaSets(namespace).map {
                        ReplicaSetState(it.name, it.owner, it.revision, it.replicas, it.readyReplicas, it.images, it.createdAt)
                    },
                pods =
                    reader.pods(namespace).map { p ->
                        PodState(
                            p.name,
                            p.phase,
                            p.node,
                            p.startedAt,
                            p.owner,
                            p.ready,
                            p.restarts,
                            p.containers.map { ContainerState(it.name, it.image, it.ready, it.restartCount, it.state, it.reason) },
                        )
                    },
                events =
                    reader.events(namespace).map {
                        EventState(it.type, it.reason, it.message, it.objectKind, it.objectName, it.count, it.lastSeen)
                    },
            )
        }
    }

    override fun openLog(
        environment: EnvironmentId,
        namespace: String,
        pod: PodName,
        container: ContainerName?,
        options: LogOptions,
    ): LogStream? {
        val reader = reader(environment)
        return call {
            reader
                .openLog(namespace, pod.value, container?.value, options.tailLines, options.limitBytes, options.follow)
                ?.let { s -> LogStream(s.input) { s.close() } }
        }
    }

    private fun reader(environment: EnvironmentId): ClusterReader = clusters[environment.value] ?: throw EnvironmentNotFoundException()

    private fun <T> call(block: () -> T): T =
        try {
            block()
        } catch (e: KubernetesClientException) {
            log.warn("대상 클러스터 호출 실패 status={} error={}", e.code, e.javaClass.name)
            throw ToolApiFailedException(e.code.takeIf { it > 0 })
        }

    private companion object {
        val log = LoggerFactory.getLogger(KubernetesRuntimeAdapter::class.java)
    }
}
