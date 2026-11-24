package io.telos.portal.delivery.application.port.inbound.rollback

import io.telos.portal.delivery.domain.model.CommitSha
import io.telos.portal.delivery.domain.model.DeliveryScope

/** 롤백 명령. target 이 null 이면 바로 이전 배포. requestedBy·requestId 는 커밋 메시지·PR 본문에 남는다 */
data class RollbackCommand(
    val scope: DeliveryScope,
    val target: CommitSha?,
    val requestedBy: String,
    val requestId: String,
)

enum class RollbackMode { COMMIT, PULL_REQUEST }

data class RollbackResult(
    val target: CommitSha,
    val mode: RollbackMode,
    /** COMMIT 일 때 만든 GitOps 커밋 */
    val gitopsCommit: CommitSha?,
    /** PULL_REQUEST 일 때 PR 주소 */
    val pullRequestUrl: String?,
)
