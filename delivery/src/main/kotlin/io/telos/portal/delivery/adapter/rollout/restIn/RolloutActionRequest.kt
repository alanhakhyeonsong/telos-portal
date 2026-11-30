package io.telos.portal.delivery.adapter.rollout.restIn

/** Rollout 동작 요청. action 은 ADVANCE(카나리 다음 단계), PROMOTE_FULL(끝까지·블루그린 전환), ABORT(중단) */
data class RolloutActionRequest(
    val action: String,
)
