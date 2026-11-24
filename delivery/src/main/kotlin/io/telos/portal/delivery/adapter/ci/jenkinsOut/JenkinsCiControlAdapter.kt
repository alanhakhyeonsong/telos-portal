package io.telos.portal.delivery.adapter.ci.jenkinsOut

import io.telos.portal.delivery.DeliveryPollEnabled
import io.telos.portal.delivery.adapter.common.config.DeliveryToolClients
import io.telos.portal.delivery.adapter.common.config.DeliveryToolsProperties
import io.telos.portal.delivery.application.port.outbound.ci.CiControlOutPort
import io.telos.portal.delivery.application.port.outbound.ci.CiLogChunk
import io.telos.portal.delivery.application.port.outbound.ci.CiQueueState
import io.telos.portal.delivery.domain.model.AppName
import io.telos.portal.delivery.domain.model.TenantId
import org.springframework.stereotype.Component

/**
 * Jenkins 빌드 실행·중단(실행 계정 telos-portal-ci-run)과 큐·로그 조회(조회 계정) (2026-11-24 실측).
 * - 앱 Job 은 파라미터 Job 이라(FORCE_TEST_FAILURE) buildWithParameters 로 기본값 실행한다 (라이브 미검증: 앱 Job 실행은 실제 빌드·배포를 일으켜 실측하지 않았다)
 * - 큐 ID 는 Jenkins 전체 번호다. 큐 항목의 Job 주소가 이 앱의 Job 경로로 끝나야 그 앱의 것으로 본다
 * - 로그의 Jenkins 주석(ESC[8mha:<직렬화된 주석>ESC[0m)은 화면에 의미가 없어 뺀다
 */
@Component
@DeliveryPollEnabled
class JenkinsCiControlAdapter(
    private val tools: DeliveryToolClients,
    private val props: DeliveryToolsProperties,
) : CiControlOutPort {
    override fun run(
        tenant: TenantId,
        app: AppName,
    ): Long? = tools.jenkinsRun.buildWithParameters(job(tenant, app))

    override fun queue(
        tenant: TenantId,
        app: AppName,
        queueId: Long,
    ): CiQueueState? {
        val item = tools.jenkins.queueItem(queueId) ?: return null
        val suffix = job(tenant, app).joinToString("") { "/job/$it" } + "/"
        if (!item.taskUrl.endsWith(suffix)) return null
        return CiQueueState(item.cancelled, item.executableNumber)
    }

    override fun cancel(
        tenant: TenantId,
        app: AppName,
        number: Long,
    ): Boolean = tools.jenkinsRun.stop(job(tenant, app), number)

    override fun log(
        tenant: TenantId,
        app: AppName,
        number: Long,
        start: Long,
    ): CiLogChunk? =
        tools.jenkins
            .progressiveText(
                job(tenant, app),
                number,
                start,
            )?.let { CiLogChunk(it.text.replace(CONSOLE_NOTE, ""), it.next, it.more) }

    private fun job(
        tenant: TenantId,
        app: AppName,
    ) = listOf(tenant.value, app.value, props.ciBranch)

    private companion object {
        val CONSOLE_NOTE = Regex("\u001B\\[8mha:[^\u001B]*\u001B\\[0m")
    }
}
