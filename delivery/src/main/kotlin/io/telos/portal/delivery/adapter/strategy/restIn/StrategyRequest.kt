package io.telos.portal.delivery.adapter.strategy.restIn

/**
 * 배포 전략 변경 요청. strategy 는 ROLLING, BLUE_GREEN, CANARY.
 * preset 은 카나리 단계 STANDARD(기본, 20% → 정지 → 50% → 정지 → 100%)·FAST(50% → 정지 → 100%), manualGate 기본 true(정지마다 포털 진행을 기다린다)
 */
data class StrategyRequest(
    val strategy: String,
    val preset: String? = null,
    val manualGate: Boolean? = null,
)
