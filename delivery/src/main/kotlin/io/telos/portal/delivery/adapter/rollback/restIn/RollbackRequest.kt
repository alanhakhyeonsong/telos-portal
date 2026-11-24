package io.telos.portal.delivery.adapter.rollback.restIn

/** 롤백 요청. targetCommitSha 를 비우면 바로 이전 배포로 되돌린다 */
data class RollbackRequest(
    val targetCommitSha: String? = null,
)
