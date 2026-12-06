package io.telos.portal.delivery.application.service.support

import io.telos.portal.delivery.DeliveryEnabled
import io.telos.portal.delivery.application.port.inbound.observe.ObserveOutcome
import io.telos.portal.delivery.application.port.outbound.record.DeliveryRecordOutPort
import io.telos.portal.delivery.domain.exception.ConcurrentUpdateException
import io.telos.portal.delivery.domain.model.BuildFinished
import io.telos.portal.delivery.domain.model.BuildStarted
import io.telos.portal.delivery.domain.model.DeliveryKey
import io.telos.portal.delivery.domain.model.DeliveryObservation
import io.telos.portal.delivery.domain.model.DeliveryRecord
import io.telos.portal.delivery.domain.model.SyncObserved
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component
import java.time.Clock
import java.util.UUID

/**
 * 관찰 하나를 기록에 반영한다 (이벤트 수신과 주기 조회가 함께 쓴다). 상태 규칙은 DeliveryRecord 가 정하고, 여기서는 읽기 → 반영 → 조건부 저장을 한다.
 * 같은 커밋에 더 새 빌드의 기록이 이미 있으면 옛 빌드의 기록은 새로 열지 않는다. V6(빌드 단위) 이전에 커밋 하나로 합쳐진 기록은 마지막
 * 빌드 번호만 남아 있어서, 조회 창의 앞 빌드가 새 기록으로 목록 맨 위에 생기지 않게 한다(과거 기록은 고치지 않는다, 계획 FX-D1).
 * 같은 기록을 동시에 고치면 저장이 겹친다. 다시 읽어 MAX_ATTEMPTS 번까지 시도하고, 그래도 겹치면 ConcurrentUpdateException
 */
@Component
@DeliveryEnabled
class DeliveryRecorder(
    private val records: DeliveryRecordOutPort,
    private val clock: Clock = Clock.systemUTC(),
) {
    fun record(
        requested: DeliveryKey,
        observation: DeliveryObservation,
    ): ObserveOutcome {
        val key = keyOf(requested, observation)
        repeat(MAX_ATTEMPTS) {
            val current = records.find(key) ?: mergedRecord(key, observation)
            if (current == null) {
                if (olderBuild(key)) return ignored(key, observation)
                val opened = DeliveryRecord.open(UUID.randomUUID(), key, observation, clock.instant()) ?: return ignored(key, observation)
                if (records.insert(opened)) return changed(ObserveOutcome.CREATED, opened)
            } else {
                val next = current.apply(observation, clock.instant()) ?: return ignored(key, observation)
                if (next.resyncPending && !current.resyncPending && currentDeployment(current)) return ignored(key, observation)
                if (records.update(next, current.version)) return changed(ObserveOutcome.ADVANCED, next)
            }
        }
        log.warn("배포 기록 동시 갱신 재시도 초과 key={} attempts={}", key, MAX_ATTEMPTS)
        throw ConcurrentUpdateException()
    }

    /**
     * 재동기화 대기는 Git 이 지금 배포가 아닌 기록으로 돌아왔을 때만이다(이전 빌드로 되돌린 롤백 커밋의 정지·중단). 지금 배포 중인 기록에
     * 이미지와 무관한 커밋(설정·전략 변경)이 들어가 점진 배포가 정지·진행 중인 것은 대기가 아니다. 대기로 남기면 지금 배포가 그 앞 기록으로 밀려
     * 화면이 이전 빌드를 지금 버전으로 보이고 롤백이 그 빌드로 내린다(2026-12-06 리뷰). 이 판정에만 범위의 최근 기록을 읽는다
     */
    private fun currentDeployment(record: DeliveryRecord): Boolean =
        DeliveryRecord.current(records.list(record.key.scope, WINDOW, null))?.key == record.key

    /** 빌드 관찰은 그 빌드의 기록이다. 빌드 번호 없는 키로 오면 관찰의 번호를 붙인다(기록 단위, FX-D1) */
    private fun keyOf(
        key: DeliveryKey,
        observation: DeliveryObservation,
    ): DeliveryKey {
        if (key.buildNumber != null) return key
        return when (observation) {
            is BuildStarted -> key.copy(buildNumber = observation.buildNumber)
            is BuildFinished -> key.copy(buildNumber = observation.buildNumber)
            else -> key
        }
    }

    /**
     * 동기화 관찰이 가리킨 빌드의 기록이 없고 그 커밋에 더 새 빌드 기록만 있으면 그 기록이다. 빌드 단위(V6) 이전에 같은 커밋 재빌드가 한 행에
     * 합쳐져 마지막 빌드 번호만 남은 경우다(값 파일은 앞 빌드를 가리킬 수 있다). 동기화는 기록을 열지 못하므로 버리면 그 커밋의 배포가 영영 반영되지 않는다.
     * 기록을 열 수 있는 관찰(빌드, GitOps 반영)은 그대로 옛 빌드 규칙(olderBuild)을 따른다
     */
    private fun mergedRecord(
        key: DeliveryKey,
        observation: DeliveryObservation,
    ): DeliveryRecord? {
        if (observation !is SyncObserved || key.buildNumber == null) return null
        val newest = records.latest(key.scope, key.commitSha) ?: return null
        val number = newest.key.buildNumber ?: return null
        return newest.takeIf { number > key.buildNumber }
    }

    private fun olderBuild(key: DeliveryKey): Boolean {
        val number = key.buildNumber ?: return false
        val newest = records.latest(key.scope, key.commitSha)?.key?.buildNumber ?: return false
        return newest > number
    }

    private fun changed(
        outcome: ObserveOutcome,
        record: DeliveryRecord,
    ): ObserveOutcome {
        log.info("배포 기록 {} key={} status={}", outcome, record.key, record.status)
        return outcome
    }

    private fun ignored(
        key: DeliveryKey,
        observation: DeliveryObservation,
    ): ObserveOutcome {
        log.debug("배포 기록 관찰 무시 key={} observation={}", key, observation.javaClass.simpleName)
        return ObserveOutcome.IGNORED
    }

    private companion object {
        val log = LoggerFactory.getLogger(DeliveryRecorder::class.java)
        const val MAX_ATTEMPTS = 3

        /** RollbackPlanner 를 부르는 유스케이스와 같은 창 */
        const val WINDOW = 50
    }
}
