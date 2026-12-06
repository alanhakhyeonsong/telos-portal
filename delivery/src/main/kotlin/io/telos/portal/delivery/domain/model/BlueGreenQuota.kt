package io.telos.portal.delivery.domain.model

import java.math.BigDecimal
import java.math.RoundingMode

/** 앱 워크로드(Deployment 또는 Rollout)의 지금 레플리카 수와 Pod 하나의 requests·limits (컨테이너 합, cpu 코어, memory 바이트) */
data class WorkloadFootprint(
    val replicas: Int,
    val cpuPerPod: BigDecimal,
    val memoryPerPod: BigDecimal,
    val cpuLimitPerPod: BigDecimal = BigDecimal.ZERO,
    val memoryLimitPerPod: BigDecimal = BigDecimal.ZERO,
)

/** 네임스페이스 ResourceQuota 하나의 hard·used (cpu 코어, memory 바이트, pods 개수) */
data class QuotaUsage(
    val name: String,
    val hard: Map<String, BigDecimal>,
    val used: Map<String, BigDecimal>,
)

enum class QuotaWarningKind {
    /** 여유가 필요량보다 적다 (preview Pod 가 Pending 으로 남을 수 있다) */
    INSUFFICIENT,

    /** 확인하지 못했다 (쿼터 없음, 워크로드 없음, 조회 실패) */
    UNVERIFIED,

    /** 롤링 전환 전에 이전 버전 ReplicaSet 이 정리됐는지 확인하지 못했다 (런타임 조회가 꺼져 있거나 이 환경에 조회 클러스터가 없음). 쿼터 경고는 아니지만 응답 warnings 를 같이 쓴다 */
    SCALE_DOWN_UNVERIFIED,
}

/** 블루그린 전환 쿼터 경고 (PD-D7: 차단하지 않는다). 수량은 사람이 읽는 표기(500m, 512Mi, 2)다 */
data class QuotaWarning(
    val environment: EnvironmentId,
    val kind: QuotaWarningKind,
    /** 쿼터 자원 키 (requests.cpu, requests.memory, pods 등). UNVERIFIED 면 null */
    val resource: String?,
    val required: String?,
    val available: String?,
    /** UNVERIFIED 사유 */
    val reason: String?,
) {
    companion object {
        fun unverified(
            environment: EnvironmentId,
            reason: String,
        ) = QuotaWarning(environment, QuotaWarningKind.UNVERIFIED, null, null, null, reason)

        fun scaleDownUnverified(
            environment: EnvironmentId,
            reason: String,
        ) = QuotaWarning(environment, QuotaWarningKind.SCALE_DOWN_UNVERIFIED, null, null, null, reason)
    }
}

/**
 * 블루그린 쿼터 계산 (계획서 핵심 로직 1-3, PD-D7). 전환 동안 preview ReplicaSet 이 지금 레플리카 수만큼 더 뜬다.
 * 필요량 = 레플리카 × Pod 당 requests·limits(cpu·memory), pods 는 레플리카 수. 여유 = hard - used. 쿼터마다 따로 보고,
 * 쿼터 hard 에 있는 키만 계산한다(테넌트 프리셋은 pods, requests.cpu, requests.memory, limits.memory)
 */
object BlueGreenQuota {
    private val CPU_KEYS = setOf("requests.cpu", "cpu")
    private val MEMORY_KEYS = setOf("requests.memory", "memory")
    private const val LIMITS_CPU = "limits.cpu"
    private const val LIMITS_MEMORY = "limits.memory"
    private const val PODS = "pods"
    private val MILLI = BigDecimal(1000)
    private val MEBI = BigDecimal(1024L * 1024L)

    fun check(
        environment: EnvironmentId,
        workload: WorkloadFootprint?,
        quotas: List<QuotaUsage>,
    ): List<QuotaWarning> {
        if (quotas.isEmpty()) return listOf(QuotaWarning.unverified(environment, "ResourceQuota 가 없습니다"))
        if (workload == null) return listOf(QuotaWarning.unverified(environment, "앱 워크로드(Deployment·Rollout)를 찾을 수 없습니다"))
        val replicas = BigDecimal(workload.replicas)
        return quotas.flatMap { q ->
            q.hard.mapNotNull { (key, hard) ->
                val (need, format) =
                    when (key) {
                        in CPU_KEYS -> replicas * workload.cpuPerPod to ::cpu
                        in MEMORY_KEYS -> replicas * workload.memoryPerPod to ::memory
                        LIMITS_CPU -> replicas * workload.cpuLimitPerPod to ::cpu
                        LIMITS_MEMORY -> replicas * workload.memoryLimitPerPod to ::memory
                        PODS -> replicas to ::count
                        else -> return@mapNotNull null
                    }
                val free = hard - (q.used[key] ?: BigDecimal.ZERO)
                if (free >= need) null else QuotaWarning(environment, QuotaWarningKind.INSUFFICIENT, key, format(need), format(free), null)
            }
        }
    }

    private fun cpu(v: BigDecimal) = "${(v * MILLI).setScale(0, RoundingMode.CEILING)}m"

    private fun memory(v: BigDecimal) = "${v.divide(MEBI, 0, RoundingMode.CEILING)}Mi"

    private fun count(v: BigDecimal) = v.setScale(0, RoundingMode.CEILING).toPlainString()
}
