package io.telos.portal.delivery.application.service.support

import io.telos.portal.delivery.application.port.outbound.scm.StrategyFile
import io.telos.portal.delivery.domain.model.CanaryPreset
import io.telos.portal.delivery.domain.model.DeliveryStrategy
import java.time.Instant

/**
 * 포털 전용 배포 전략 파일 apps/<app>/values-strategy.yaml (PD-D3). 파일을 통째로 쓴다(사람 파일 values.yaml 은 건드리지 않는다).
 * 값은 모두 열거 값이라 YAML 따옴표가 필요 없다. 1단계(detach) 시각은 주석으로 둔다(차트 스키마가 모르는 키를 거부한다)
 */
object StrategyFiles {
    /** 주석 접두. 읽는 쪽(GitHub 어댑터)이 같은 문자열로 찾는다 */
    const val REQUESTED_AT_PREFIX = "# telos-portal detach-requested-at: "

    /** 바로 쓰는 전략(롤링 → 점진, 점진 사이, 2단계 롤링) */
    fun direct(
        strategy: DeliveryStrategy,
        preset: CanaryPreset,
        manualGate: Boolean,
    ): StrategyFile =
        when (strategy) {
            DeliveryStrategy.ROLLING -> StrategyFile(strategy.chartValue, null, null, false, null)
            DeliveryStrategy.BLUE_GREEN -> StrategyFile(strategy.chartValue, null, manualGate, false, null)
            DeliveryStrategy.CANARY -> StrategyFile(strategy.chartValue, preset.chartValue, manualGate, false, null)
        }

    /** 점진 → 롤링 1단계: 지금 점진 전략 그대로 Service·라우트만 놓는다 (ADR 0035 실측 8·9) */
    fun detach(
        current: DeliveryStrategy,
        now: Instant,
    ): StrategyFile = StrategyFile(current.chartValue, null, null, true, now)

    /** 시각 주석을 빼고 같은 값이면 true (같은 값을 다시 쓰지 않는다, 1단계 시각도 처음 것을 둔다) */
    fun same(
        a: StrategyFile?,
        b: StrategyFile,
    ): Boolean = a != null && a.copy(requestedAt = null) == b.copy(requestedAt = null)

    fun render(file: StrategyFile): String =
        buildString {
            appendLine("# 배포 전략 (Telos 포털이 쓴다. 사람은 values.yaml·envs/<env>/values.yaml 을 고친다). design.md §4.5, ADR 0035")
            file.requestedAt?.let { appendLine("$REQUESTED_AT_PREFIX$it") }
            appendLine("workload:")
            appendLine("  strategy: ${file.strategy}")
            if (file.preset != null || file.manualGate != null || file.detach) {
                appendLine("  progressive:")
                file.preset?.let { appendLine("    preset: $it") }
                file.manualGate?.let { appendLine("    manualGate: $it") }
                if (file.detach) appendLine("    detach: true")
            }
        }
}
