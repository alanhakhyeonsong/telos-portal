package io.telos.portal.delivery.application.port.outbound.record

import io.telos.portal.delivery.domain.model.CommitSha
import io.telos.portal.delivery.domain.model.DeliveryCursor
import io.telos.portal.delivery.domain.model.DeliveryKey
import io.telos.portal.delivery.domain.model.DeliveryRecord
import io.telos.portal.delivery.domain.model.DeliveryScope
import java.time.Instant

/** 배포 기록 저장소 (포털 DB). 갱신은 version 으로 낙관적 잠금을 한다 */
interface DeliveryRecordOutPort {
    /** 키의 기록(빌드 번호까지 같은 것, null 은 null 끼리). 없으면 null */
    fun find(key: DeliveryKey): DeliveryRecord?

    /** 커밋의 기록 중 빌드 번호가 가장 큰 것(빌드 번호가 없는 기록은 가장 작게 본다). 없으면 null */
    fun latest(
        scope: DeliveryScope,
        commitSha: CommitSha,
    ): DeliveryRecord?

    /** 새 기록을 넣는다. 같은 키가 이미 있으면(다른 요청이 먼저 열었다) 넣지 않고 false */
    fun insert(record: DeliveryRecord): Boolean

    /** 저장된 version 이 expectedVersion 일 때만 바꾸고 version 을 하나 올린다. 그사이 다른 갱신이 있었으면 false */
    fun update(
        record: DeliveryRecord,
        expectedVersion: Long,
    ): Boolean

    /**
     * 처음 본 시각이 cutoff 보다 앞인 기록을 지운다. 단 범위(팀·앱·환경)마다 처음 본 시각이 가장 늦은 DEPLOYED 기록 keepDeployed 개는 남긴다.
     * 지운 수를 돌려준다
     */
    fun purge(
        cutoff: Instant,
        keepDeployed: Int,
    ): Int

    /** 범위의 기록을 처음 본 시각 내림차순(같으면 id 내림차순)으로 최대 limit 개. after 가 있으면 그 위치 다음부터 */
    fun list(
        scope: DeliveryScope,
        limit: Int,
        after: DeliveryCursor?,
    ): List<DeliveryRecord>
}
