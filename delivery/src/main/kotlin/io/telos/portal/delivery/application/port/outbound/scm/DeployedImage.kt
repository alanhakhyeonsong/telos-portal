package io.telos.portal.delivery.application.port.outbound.scm

import io.telos.portal.delivery.domain.model.CommitSha
import io.telos.portal.delivery.domain.model.ImageDigest

data class DeployedImage(
    val sourceSha: CommitSha,
    val digest: ImageDigest?,
)
