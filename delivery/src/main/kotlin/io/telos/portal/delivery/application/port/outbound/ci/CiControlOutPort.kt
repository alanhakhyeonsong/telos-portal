package io.telos.portal.delivery.application.port.outbound.ci

import io.telos.portal.delivery.domain.model.AppName
import io.telos.portal.delivery.domain.model.TenantId

/**
 * CI 엔진(ci-engine 역할) 빌드 실행·중단과 로그·큐 조회. 실행·중단은 포털 실행 계정, 조회는 조회 계정이다 (ADR 0017, design.md §3.11.4).
 * 대상은 앱의 배포 브랜치 Job 이다. 도구 호출이 실패하면 ToolApiException
 */
interface CiControlOutPort {
    /** 빌드를 큐에 넣고 큐 항목 ID 를 준다. Job 이 없으면 null */
    fun run(
        tenant: TenantId,
        app: AppName,
    ): Long?

    /** 그 앱 Job 의 큐 항목. 없거나(지워짐) 다른 Job 의 것이면 null */
    fun queue(
        tenant: TenantId,
        app: AppName,
        queueId: Long,
    ): CiQueueState?

    /** 빌드 중단을 요청한다. 빌드가 없으면 false (끝난 빌드는 true, 바뀌는 것이 없다) */
    fun cancel(
        tenant: TenantId,
        app: AppName,
        number: Long,
    ): Boolean

    /** start 바이트부터의 로그 조각 (도구 내부 주석은 뺀다). 빌드가 없으면 null */
    fun log(
        tenant: TenantId,
        app: AppName,
        number: Long,
        start: Long,
    ): CiLogChunk?
}
