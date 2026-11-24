package io.telos.portal.runtime.application.port.outbound.cluster

import java.io.InputStream
import java.time.Instant

data class RuntimeSnapshot(
    val deployments: List<DeploymentState>,
    val replicaSets: List<ReplicaSetState>,
    val pods: List<PodState>,
    val events: List<EventState>,
)

data class DeploymentState(
    val name: String,
    val replicas: Int,
    val readyReplicas: Int,
    val updatedReplicas: Int,
    val availableReplicas: Int,
    val images: List<String>,
    val revision: String?,
    val conditions: List<ConditionState>,
)

data class ConditionState(
    val type: String,
    val status: String,
    val reason: String?,
    val message: String?,
)

data class ReplicaSetState(
    val name: String,
    val owner: String?,
    val revision: String?,
    val replicas: Int,
    val readyReplicas: Int,
    val images: List<String>,
    val createdAt: Instant?,
)

data class PodState(
    val name: String,
    val phase: String?,
    val node: String?,
    val startedAt: Instant?,
    val owner: String?,
    val ready: Boolean,
    val restarts: Int,
    val containers: List<ContainerState>,
)

data class ContainerState(
    val name: String,
    val image: String?,
    val ready: Boolean,
    val restartCount: Int,
    val state: String,
    val reason: String?,
)

data class EventState(
    val type: String?,
    val reason: String?,
    val message: String?,
    val objectKind: String?,
    val objectName: String?,
    val count: Int,
    val lastSeen: Instant?,
)

/** 로그 요청 상한 (API 서버가 자른다) */
data class LogOptions(
    val tailLines: Int,
    val limitBytes: Int,
    val follow: Boolean,
)

/** 열린 로그. 다 읽거나 그만 읽으면 close 한다 */
class LogStream(
    val input: InputStream,
    private val onClose: () -> Unit,
) : AutoCloseable {
    override fun close() = onClose()
}
