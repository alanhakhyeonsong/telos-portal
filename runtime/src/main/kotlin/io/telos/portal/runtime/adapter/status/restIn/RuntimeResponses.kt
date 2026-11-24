package io.telos.portal.runtime.adapter.status.restIn

import io.telos.portal.runtime.application.port.outbound.cluster.RuntimeSnapshot
import java.time.Instant

/** 앱 런타임 상태 (CLAUDE.md §5-1). 쓰기 버튼(재시작, exec)은 두지 않는다 (design.md §3.11.1) */
data class RuntimeResponse(
    val deployments: List<DeploymentResponse>,
    val replicaSets: List<ReplicaSetResponse>,
    val pods: List<PodResponse>,
    val events: List<EventResponse>,
) {
    companion object {
        fun from(s: RuntimeSnapshot) =
            RuntimeResponse(
                deployments =
                    s.deployments.map { d ->
                        DeploymentResponse(
                            d.name,
                            d.replicas,
                            d.readyReplicas,
                            d.updatedReplicas,
                            d.availableReplicas,
                            d.images,
                            d.revision,
                            d.conditions.map { ConditionResponse(it.type, it.status, it.reason, it.message) },
                        )
                    },
                replicaSets =
                    s.replicaSets.map {
                        ReplicaSetResponse(it.name, it.owner, it.revision, it.replicas, it.readyReplicas, it.images, it.createdAt)
                    },
                pods =
                    s.pods.map { p ->
                        PodResponse(
                            p.name,
                            p.phase,
                            p.node,
                            p.startedAt,
                            p.owner,
                            p.ready,
                            p.restarts,
                            p.containers.map {
                                ContainerResponse(
                                    it.name,
                                    it.image,
                                    it.ready,
                                    it.restartCount,
                                    it.state.uppercase(),
                                    it.reason,
                                )
                            },
                        )
                    },
                events =
                    s.events.map {
                        EventResponse(
                            it.type,
                            it.reason,
                            it.message,
                            it.objectKind,
                            it.objectName,
                            it.count,
                            it.lastSeen,
                        )
                    },
            )
    }
}

data class DeploymentResponse(
    val name: String,
    val replicas: Int,
    val readyReplicas: Int,
    val updatedReplicas: Int,
    val availableReplicas: Int,
    val images: List<String>,
    val revision: String?,
    val conditions: List<ConditionResponse>,
)

data class ConditionResponse(
    val type: String,
    val status: String,
    val reason: String?,
    val message: String?,
)

data class ReplicaSetResponse(
    val name: String,
    val owner: String?,
    val revision: String?,
    val replicas: Int,
    val readyReplicas: Int,
    val images: List<String>,
    val createdAt: Instant?,
)

data class PodResponse(
    val name: String,
    /** Kubernetes 원문 (Pending, Running, Succeeded, Failed, Unknown) */
    val phase: String?,
    val node: String?,
    val startedAt: Instant?,
    val owner: String?,
    val ready: Boolean,
    val restarts: Int,
    val containers: List<ContainerResponse>,
)

data class ContainerResponse(
    val name: String,
    val image: String?,
    val ready: Boolean,
    val restartCount: Int,
    /** RUNNING, WAITING, TERMINATED, UNKNOWN */
    val state: String,
    /** Kubernetes 원문 (CrashLoopBackOff, OOMKilled 등) */
    val reason: String?,
)

data class EventResponse(
    /** Kubernetes 원문 (Normal, Warning) */
    val type: String?,
    val reason: String?,
    val message: String?,
    val objectKind: String?,
    val objectName: String?,
    val count: Int,
    val lastSeen: Instant?,
)

/** SSE log 이벤트 본문 (줄 묶음) */
data class PodLogEventResponse(
    val lines: List<String>,
)

/** SSE end 이벤트 본문 */
data class PodLogEndResponse(
    /** COMPLETED(로그가 끝남), LINE_LIMIT, BYTE_LIMIT, TIME_LIMIT */
    val reason: String,
)
