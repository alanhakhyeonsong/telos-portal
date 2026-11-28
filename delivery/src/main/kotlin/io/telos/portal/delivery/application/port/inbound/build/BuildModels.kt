package io.telos.portal.delivery.application.port.inbound.build

import io.telos.portal.delivery.domain.model.AppName
import io.telos.portal.delivery.domain.model.BuildResult
import io.telos.portal.delivery.domain.model.CommitSha
import java.time.Instant

data class BuildSummaryResult(
    val number: Long,
    val sourceSha: CommitSha,
    /** 진행 중이면 null */
    val result: BuildResult?,
    val startedAt: Instant,
    val finishedAt: Instant?,
)

enum class QueueState { WAITING, STARTED, CANCELLED }

data class QueueStatusResult(
    val state: QueueState,
    val buildNumber: Long?,
)

class LogChunkResult(
    val text: String,
    val next: Long,
    val more: Boolean,
)

data class BuildSourceResult(
    /** 앱의 배포 브랜치 CI Job 이 있다 */
    val ownJob: Boolean,
    /** 자기 Job 이 없을 때 이미지를 게시한 같은 팀 앱. 모르면 null */
    val publishedBy: AppName?,
)
