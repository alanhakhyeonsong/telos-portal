package io.telos.portal.delivery.application

import io.telos.portal.delivery.application.port.outbound.ci.CiBuild
import io.telos.portal.delivery.application.port.outbound.ci.CiDeployment
import io.telos.portal.delivery.domain.model.BuildResult
import io.telos.portal.delivery.domain.model.CommitSha
import io.telos.portal.delivery.domain.model.DeliveryFixtures
import io.telos.portal.delivery.domain.model.EnvironmentId
import io.telos.portal.delivery.domain.model.ImageInfo

/** 조회 시험용 CI 빌드 */
object PollFixtures {
    fun build(
        n: Long,
        sha: CommitSha,
        deployed: Boolean = true,
        result: BuildResult? = BuildResult.SUCCESS,
    ) = CiBuild(
        number = n,
        sourceSha = sha,
        startedAt = DeliveryFixtures.at(n),
        finishedAt = result?.let { DeliveryFixtures.at(n + 1) },
        result = result,
        image = if (result == BuildResult.SUCCESS) ImageInfo(DeliveryFixtures.DIGEST, true) else null,
        deployment =
            if (deployed &&
                result == BuildResult.SUCCESS
            ) {
                CiDeployment(EnvironmentId("alpha"), CommitSha("${n % 10}".repeat(40)))
            } else {
                null
            },
    )
}
