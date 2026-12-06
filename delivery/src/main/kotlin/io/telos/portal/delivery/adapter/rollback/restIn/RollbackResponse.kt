package io.telos.portal.delivery.adapter.rollback.restIn

import io.telos.portal.delivery.application.port.inbound.rollback.RollbackResult

/** 롤백 접수 (CLAUDE.md §5-1). 배포 결과는 Location 의 배포 기록(동기화)으로 본다 */
data class RollbackResponse(
    /** 되돌린 대상 소스 커밋 */
    val targetCommitSha: String,
    /** 되돌린 대상 빌드 번호. 빌드를 모르는 기록이면 null */
    val targetBuildNumber: Long?,
    /** COMMIT(Alpha: 기본 브랜치에 바로 커밋), PULL_REQUEST(그 밖의 환경: 승인 뒤 병합) */
    val mode: String,
    val gitopsCommit: String?,
    val pullRequestUrl: String?,
) {
    companion object {
        fun from(r: RollbackResult) =
            RollbackResponse(r.target.value, r.targetBuildNumber, r.mode.name, r.gitopsCommit?.value, r.pullRequestUrl)
    }
}
