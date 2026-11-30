package io.telos.portal.delivery.application.port.outbound.scm

import java.time.Instant

/**
 * 포털 전용 배포 전략 파일 apps/<app>/values-strategy.yaml 의 값 (PD-D3, 표준 앱 차트 workload.strategy·progressive).
 * 키가 없으면 null(차트 기본값). requestedAt 은 1단계(detach)를 쓴 시각이고 파일 주석에 둔다(차트 스키마가 모르는 키를 거부한다)
 */
data class StrategyFile(
    val strategy: String?,
    val preset: String?,
    val manualGate: Boolean?,
    val detach: Boolean,
    val requestedAt: Instant?,
)
