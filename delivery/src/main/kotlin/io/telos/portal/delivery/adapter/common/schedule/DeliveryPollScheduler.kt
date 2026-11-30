package io.telos.portal.delivery.adapter.common.schedule

import io.telos.portal.delivery.DeliveryPollEnabled
import io.telos.portal.delivery.application.port.inbound.poll.PollDeliveriesInPort
import io.telos.portal.delivery.application.port.inbound.strategy.ContinueStrategySwitchInPort
import io.telos.portal.delivery.application.service.support.ToolFailures
import org.slf4j.LoggerFactory
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component

/**
 * 배포 기록 주기 조회 (기본 60초, design.md §3.11.3). 앞 조회가 끝난 뒤 간격을 센다(겹치지 않는다).
 * 포털 복제본이 여럿이면 각자 조회한다. 관찰이 멱등이고 저장이 낙관적 잠금이라 결과는 같다(호출 수만 는다).
 * 같은 주기에 점진 → 롤링 전환 2단계도 이어 간다(ADR 0035). 복제본이 겹쳐 같은 2단계를 쓰면 뒤 커밋이 파일 sha 충돌로 실패하고 다음 주기에 끝난 것을 본다
 */
@Component
@DeliveryPollEnabled
class DeliveryPollScheduler(
    private val poll: PollDeliveriesInPort,
    private val strategySwitch: ContinueStrategySwitchInPort,
) {
    @Scheduled(
        initialDelayString = "\${telos.portal.delivery.poll.initial-delay:10s}",
        fixedDelayString = "\${telos.portal.delivery.poll.interval:60s}",
    )
    fun run() {
        try {
            val report = poll.poll()
            if (report.changed > 0 || report.failures.isNotEmpty()) {
                log.info("배포 기록 조회 targets={} changed={} failures={}", report.targets, report.changed, report.failures.size)
            } else {
                log.debug("배포 기록 조회 targets={} changed=0", report.targets)
            }
        } catch (
            @Suppress("TooGenericExceptionCaught") e: RuntimeException,
        ) {
            // 다음 주기에 다시 한다. 도구 응답 원문은 남기지 않는다
            log.warn("배포 기록 조회 대상 목록 실패 summary={} causes={}", ToolFailures.summary(e), ToolFailures.causes(e))
        }
        try {
            val report = strategySwitch.continueSwitches()
            if (report.advanced > 0 || report.stalled > 0) {
                log.info("전략 전환 확인 advanced={} stalled={}", report.advanced, report.stalled)
            }
        } catch (
            @Suppress("TooGenericExceptionCaught") e: RuntimeException,
        ) {
            log.warn("전략 전환 대상 목록 실패 summary={} causes={}", ToolFailures.summary(e), ToolFailures.causes(e))
        }
    }

    private companion object {
        val log = LoggerFactory.getLogger(DeliveryPollScheduler::class.java)
    }
}
