package io.telos.portal.delivery.application.port.outbound.ci

import io.telos.portal.delivery.domain.model.AppName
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
    /**
     * 이 커밋에 이미지를 함께 쓴 같은 팀 앱(주 앱 포함, deploy.json apps). 비면 주 앱 하나다.
     * 파이프라인 alsoPublish(계획 provisioner-in-cluster PI-D7)가 쓴다
     */
    val apps: List<AppName> = emptyList(),
)

data class CiQueueState(
    val cancelled: Boolean,
    /** 빌드가 시작됐으면 그 번호 */
    val buildNumber: Long?,
)

/** 로그 조각. next 는 다음 읽기 위치(바이트), more 는 빌드가 아직 로그를 쓰고 있는지다 */
class CiLogChunk(
    val text: String,
    val next: Long,
    val more: Boolean,
)
