package io.telos.portal.delivery.adapter.rollback.restIn

/**
 * 롤백 요청. targetCommitSha 를 비우면 바로 이전 배포로 되돌린다. targetBuildNumber 는 그 커밋의 어느 빌드인지다(재빌드 구분, FX-D1).
 * 비우면 그 커밋의 가장 최근 후보다. targetCommitSha 없이 주면 400 이다
 */
data class RollbackRequest(
    val targetCommitSha: String? = null,
    val targetBuildNumber: Long? = null,
)
