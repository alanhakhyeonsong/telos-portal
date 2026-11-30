package io.telos.portal.delivery.domain.model

import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.math.BigDecimal

/** 블루그린 쿼터 여유 계산 (PD-D7): 필요량 = 레플리카 × Pod requests, pods = 레플리카. 여유 = hard - used */
class BlueGreenQuotaTest {
    private val env = EnvironmentId("alpha")
    private val mi = BigDecimal(1024L * 1024L)

    /** 레플리카 2, Pod 당 cpu 250m·memory 256Mi, limits.memory 512Mi → 필요 500m, 512Mi, limits 1024Mi, pods 2 */
    private val workload = WorkloadFootprint(2, BigDecimal("0.25"), BigDecimal(256) * mi, BigDecimal.ZERO, BigDecimal(512) * mi)

    private fun quota(
        cpuFree: String,
        memFreeMi: Long,
        podsFree: Int,
        limitsFreeMi: Long = 1024,
    ) = QuotaUsage(
        "telos-tenant",
        mapOf(
            "requests.cpu" to BigDecimal(2),
            "requests.memory" to BigDecimal(3072) * mi,
            "pods" to BigDecimal(4),
            "limits.memory" to BigDecimal(5120) * mi,
        ),
        mapOf(
            "requests.cpu" to BigDecimal(2) - BigDecimal(cpuFree),
            "requests.memory" to BigDecimal(3072 - memFreeMi) * mi,
            "pods" to BigDecimal(4 - podsFree),
            "limits.memory" to BigDecimal(5120 - limitsFreeMi) * mi,
        ),
    )

    @Test
    fun `여유가 충분하면(경계 - 여유 = 필요량) 경고가 없다`() {
        BlueGreenQuota.check(env, workload, listOf(quota("0.5", 512, 2))).shouldBeEmpty()
    }

    @Test
    fun `cpu 가 부족하면 자원·필요량·여유를 준다`() {
        BlueGreenQuota.check(env, workload, listOf(quota("0.499", 1024, 4))) shouldBe
            listOf(QuotaWarning(env, QuotaWarningKind.INSUFFICIENT, "requests.cpu", "500m", "499m", null))
    }

    @Test
    fun `pods·memory 가 부족하면 각각 경고한다`() {
        val warnings = BlueGreenQuota.check(env, workload, listOf(quota("1", 511, 1)))
        warnings.map { Triple(it.resource, it.required, it.available) } shouldBe
            listOf(Triple("requests.memory", "512Mi", "511Mi"), Triple("pods", "2", "1"))
    }

    @Test
    fun `쿼터가 없거나 워크로드를 못 찾으면 확인 못함`() {
        BlueGreenQuota.check(env, workload, emptyList()).single().let {
            it.kind shouldBe QuotaWarningKind.UNVERIFIED
            it.reason shouldBe "ResourceQuota 가 없습니다"
        }
        BlueGreenQuota.check(env, null, listOf(quota("1", 1024, 4))).single().kind shouldBe QuotaWarningKind.UNVERIFIED
    }

    @Test
    fun `limits memory 가 부족하면 경고한다 (쿼터에 limits cpu 키가 없으면 계산하지 않는다)`() {
        BlueGreenQuota.check(env, workload, listOf(quota("1", 1024, 4, limitsFreeMi = 1023))) shouldBe
            listOf(QuotaWarning(env, QuotaWarningKind.INSUFFICIENT, "limits.memory", "1024Mi", "1023Mi", null))
    }
}
