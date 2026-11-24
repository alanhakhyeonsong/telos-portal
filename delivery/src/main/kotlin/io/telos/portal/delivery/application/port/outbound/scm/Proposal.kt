package io.telos.portal.delivery.application.port.outbound.scm

/** GitOps 저장소 PR 상태 */
data class Proposal(
    val url: String,
    val open: Boolean,
    val merged: Boolean,
)
