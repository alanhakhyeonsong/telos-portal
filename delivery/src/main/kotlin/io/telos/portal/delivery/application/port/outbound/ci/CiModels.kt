package io.telos.portal.delivery.application.port.outbound.ci

import io.telos.portal.delivery.domain.model.BuildResult
import io.telos.portal.delivery.domain.model.CommitSha
import io.telos.portal.delivery.domain.model.EnvironmentId
import io.telos.portal.delivery.domain.model.ImageInfo
import java.time.Instant

data class CiBuild(
    val number: Long,
    val sourceSha: CommitSha,
    val startedAt: Instant,
    /** 진행 중이면 null */
    val finishedAt: Instant?,
    /** 진행 중이면 null */
    val result: BuildResult?,
    /** 게시한 이미지. 게시 전에 끝났으면 null */
    val image: ImageInfo?,
    /** 이 빌드가 GitOps 에 반영한 배포. 자동 배포하지 않았으면 null */
    val deployment: CiDeployment?,
)

data class CiDeployment(
    val environment: EnvironmentId,
    val gitopsCommit: CommitSha,
)
