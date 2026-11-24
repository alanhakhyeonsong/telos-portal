package io.telos.portal.delivery.application.service

import io.telos.portal.delivery.DeliveryPollEnabled
import io.telos.portal.delivery.application.port.inbound.poll.PollDeliveriesInPort
import io.telos.portal.delivery.application.port.inbound.poll.PollFailure
import io.telos.portal.delivery.application.port.inbound.poll.PollReport
import io.telos.portal.delivery.application.port.outbound.cd.SyncStateOutPort
import io.telos.portal.delivery.application.service.support.DeliveryReconciler
import io.telos.portal.delivery.application.service.support.ToolFailures
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service

/**
 * 주기 조회 (design.md §3.11.3, 5-5 P4). 이벤트가 빠지거나 순서가 바뀌어도 이 조회가 기록을 실제 상태로 맞춘다.
 * 테넌트 앱 전체를 돌며 앱마다 DeliveryReconciler 로 맞춘다. 앱 하나가 실패해도 다른 앱은 계속한다
 */
@Service
@DeliveryPollEnabled
class PollDeliveriesUseCase(
    private val syncStates: SyncStateOutPort,
    private val reconciler: DeliveryReconciler,
) : PollDeliveriesInPort {
    override fun poll(): PollReport {
        val targets = syncStates.applications()
        var changed = 0
        val failures = mutableListOf<PollFailure>()
        for (target in targets) {
            try {
                changed += reconciler.reconcile(target)
            } catch (
                @Suppress("TooGenericExceptionCaught") e: RuntimeException,
            ) {
                log.warn("배포 기록 조회 실패 scope={} summary={} causes={}", target.scope, ToolFailures.summary(e), ToolFailures.causes(e))
                failures += PollFailure(target.scope, ToolFailures.summary(e))
            }
        }
        return PollReport(targets.size, changed, failures)
    }

    private companion object {
        val log = LoggerFactory.getLogger(PollDeliveriesUseCase::class.java)
    }
}
