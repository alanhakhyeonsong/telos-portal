package io.telos.portal.common.kubernetes

import java.io.InputStream
import java.time.Instant

data class KubePod(
    val name: String,
    val phase: String?,
    val node: String?,
    val startedAt: Instant?,
    /** 소유자(ReplicaSet 등) 이름 */
    val owner: String?,
    val containers: List<KubeContainer>,
    val ready: Boolean,
    val restarts: Int,
)

data class KubeContainer(
    val name: String,
    val image: String?,
    val ready: Boolean,
    val restartCount: Int,
    /** running, waiting, terminated, unknown */
    val state: String,
    /** waiting·terminated 이유 (CrashLoopBackOff, OOMKilled 등) */
    val reason: String?,
)

data class KubeDeployment(
    val name: String,
    val replicas: Int,
    val readyReplicas: Int,
    val updatedReplicas: Int,
    val availableReplicas: Int,
    val images: List<String>,
    val revision: String?,
    val conditions: List<KubeCondition>,
)

data class KubeCondition(
    val type: String,
    val status: String,
    val reason: String?,
    val message: String?,
)

data class KubeReplicaSet(
    val name: String,
    val owner: String?,
    val revision: String?,
    val replicas: Int,
    val readyReplicas: Int,
    val images: List<String>,
    val createdAt: Instant?,
)

data class KubeEvent(
    /** Normal, Warning */
    val type: String?,
    val reason: String?,
    val message: String?,
    val objectKind: String?,
    val objectName: String?,
    val count: Int,
    val lastSeen: Instant?,
)

/** 열린 로그. 다 읽거나 그만 읽으면 close 한다 */
class KubeLogStream(
    val input: InputStream,
    private val onClose: () -> Unit,
) : AutoCloseable {
    override fun close() = onClose()
}
