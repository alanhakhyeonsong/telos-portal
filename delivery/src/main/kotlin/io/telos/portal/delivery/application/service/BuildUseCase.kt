package io.telos.portal.delivery.application.service

import io.telos.portal.common.http.ToolApiException
import io.telos.portal.delivery.DeliveryPollEnabled
import io.telos.portal.delivery.application.port.inbound.app.AppKey
import io.telos.portal.delivery.application.port.inbound.build.BuildInPort
import io.telos.portal.delivery.application.port.inbound.build.BuildSummaryResult
import io.telos.portal.delivery.application.port.inbound.build.LogChunkResult
import io.telos.portal.delivery.application.port.inbound.build.QueueState
import io.telos.portal.delivery.application.port.inbound.build.QueueStatusResult
import io.telos.portal.delivery.application.port.outbound.ci.CiBuildOutPort
import io.telos.portal.delivery.application.port.outbound.ci.CiControlOutPort
import io.telos.portal.delivery.application.service.support.ToolFailures
import io.telos.portal.delivery.domain.exception.BuildNotFoundException
import io.telos.portal.delivery.domain.exception.ToolApiFailedException
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service

/**
 * 빌드 실행·중단·조회 (design.md §3.11.4: 포털 계정은 실행 전용, 클러스터에 쓰지 않는다). 도구 실패는 역할 이름(ci-engine)으로 알리고
 * 원문(메서드·경로·상태)은 로그에 남긴다. 실행·중단은 요청 추적 ID(MDC)와 함께 남긴다(감사 기록의 같은 ID 로 누가 했는지 잇는다)
 */
@Service
@DeliveryPollEnabled
class BuildUseCase(
    private val builds: CiBuildOutPort,
    private val control: CiControlOutPort,
) : BuildInPort {
    override fun recent(
        app: AppKey,
        limit: Int,
    ): List<BuildSummaryResult> =
        tool { builds.recentBuilds(app.tenant, app.app, limit) }
            .map { BuildSummaryResult(it.number, it.sourceSha, it.result, it.startedAt, it.finishedAt) }

    override fun run(app: AppKey): Long {
        val queueId = tool { control.run(app.tenant, app.app) } ?: throw BuildNotFoundException()
        log.info("빌드 실행 요청 app={} queueId={}", app, queueId)
        return queueId
    }

    override fun queue(
        app: AppKey,
        queueId: Long,
    ): QueueStatusResult {
        val q = tool { control.queue(app.tenant, app.app, queueId) } ?: throw BuildNotFoundException()
        return when {
            q.cancelled -> QueueStatusResult(QueueState.CANCELLED, null)
            q.buildNumber != null -> QueueStatusResult(QueueState.STARTED, q.buildNumber)
            else -> QueueStatusResult(QueueState.WAITING, null)
        }
    }

    override fun cancel(
        app: AppKey,
        number: Long,
    ) {
        if (!tool { control.cancel(app.tenant, app.app, number) }) throw BuildNotFoundException()
        log.info("빌드 중단 요청 app={} build={}", app, number)
    }

    override fun log(
        app: AppKey,
        number: Long,
        start: Long,
    ): LogChunkResult {
        val chunk = tool { control.log(app.tenant, app.app, number, start) } ?: throw BuildNotFoundException()
        return LogChunkResult(chunk.text, chunk.next, chunk.more)
    }

    private fun <T> tool(call: () -> T): T =
        try {
            call()
        } catch (e: ToolApiException) {
            log.warn("CI 엔진 호출 실패 summary={}", ToolFailures.summary(e))
            throw ToolApiFailedException(ROLE, e.status)
        }

    private companion object {
        val log = LoggerFactory.getLogger(BuildUseCase::class.java)
        const val ROLE = "ci-engine"
    }
}
