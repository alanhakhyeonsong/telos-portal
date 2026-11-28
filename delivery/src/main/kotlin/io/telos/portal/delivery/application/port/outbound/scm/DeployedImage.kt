package io.telos.portal.delivery.application.port.outbound.scm

import io.telos.portal.delivery.domain.model.CommitSha
import io.telos.portal.delivery.domain.model.ImageDigest

data class DeployedImage(
    val sourceSha: CommitSha,
    val digest: ImageDigest?,
    /** 값 파일 trace.buildId (CI 빌드 ID, Jenkins BUILD_TAG). 게시한 앱을 찾는 데 쓴다(BuildPublishers). 없으면 null */
    val buildId: String? = null,
)
