package io.telos.portal.delivery.application.service

import io.telos.portal.common.http.ToolApiException
import io.telos.portal.delivery.DeliveryPollEnabled
import io.telos.portal.delivery.application.port.inbound.rollout.GetRolloutInPort
import io.telos.portal.delivery.application.port.inbound.rollout.RolloutResult
import io.telos.portal.delivery.application.port.outbound.cd.SyncStateOutPort
import io.telos.portal.delivery.application.port.outbound.record.DeliveryRecordOutPort
import io.telos.portal.delivery.application.port.outbound.rollout.RolloutStateOutPort
import io.telos.portal.delivery.application.port.outbound.scm.AppDefinitionOutPort
import io.telos.portal.delivery.application.service.support.ToolCalls
import io.telos.portal.delivery.application.service.support.ToolCalls.GITOPS_CD
import io.telos.portal.delivery.application.service.support.ToolCalls.SOURCE_CONTROL
import io.telos.portal.delivery.application.service.support.ToolFailures
import io.telos.portal.delivery.domain.exception.AppNotFoundException
import io.telos.portal.delivery.domain.model.DeliveryRecord
import io.telos.portal.delivery.domain.model.DeliveryScope
import io.telos.portal.delivery.domain.model.DeliveryStatus
import io.telos.portal.delivery.domain.model.RolloutView
import io.telos.portal.delivery.domain.model.StrategySwitch
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import java.time.Clock

/**
 * 점진 배포 상태 조회 (계획서 핵심 로직 2, ADR 0035). Rollout 은 조회 계정으로 Argo CD 리소스 API 에서 읽고,
 * 점진 → 롤링 전환 진행은 Git 의 values-strategy.yaml(detach: true)에서 읽는다. 배포 기록 상태 기계는 바꾸지 않는다(PD-D6)
 */
@Service
@DeliveryPollEnabled
class GetRolloutUseCase(
    private val syncStates: SyncStateOutPort,
    private val rollouts: RolloutStateOutPort,
    private val definitions: AppDefinitionOutPort,
    private val records: DeliveryRecordOutPort,
    private val clock: Clock = Clock.systemUTC(),
) : GetRolloutInPort {
    override fun rollout(scope: DeliveryScope): RolloutResult {
        val app = ToolCalls.call(GITOPS_CD) { syncStates.application(scope) } ?: throw AppNotFoundException()
        val observed = ToolCalls.call(GITOPS_CD) { rollouts.rollout(scope) } ?: throw AppNotFoundException()
        val file = ToolCalls.call(SOURCE_CONTROL) { definitions.strategyFile(app.repository, scope.app, BASE) }
        val switch = file?.takeIf { it.detach }?.let { StrategySwitch.of(it.requestedAt, clock.instant()) }
        return RolloutResult(observed.view, switch)
    }

    override fun forDelivery(record: DeliveryRecord): RolloutView? {
        if (record.status != DeliveryStatus.GITOPS_APPLIED) return null
        val scope = record.key.scope
        if (records.list(scope, 1, null).firstOrNull()?.key != record.key) return null
        return try {
            rollouts.rollout(scope)?.view
        } catch (e: ToolApiException) {
            // 상세는 배포 기록이 본체다. 부가 패널 조회 실패로 상세를 실패시키지 않고 요약만 남긴다 (PD-D6)
            log.warn("배포 기록 상세의 Rollout 조회 실패 scope={} summary={}", scope, ToolFailures.summary(e))
            null
        }
    }

    private companion object {
        val log = LoggerFactory.getLogger(GetRolloutUseCase::class.java)
        const val BASE = "main"
    }
}
