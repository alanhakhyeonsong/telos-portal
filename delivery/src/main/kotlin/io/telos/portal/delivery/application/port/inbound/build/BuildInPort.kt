package io.telos.portal.delivery.application.port.inbound.build

import io.telos.portal.delivery.application.port.inbound.app.AppKey

/**
 * 앱 상세 > 빌드 (design.md §3.13.5): 최근 빌드, 실행, 큐 상태, 중단, 로그. 인가는 부르는 쪽(들어오는 어댑터)이 먼저 한다.
 * 도구 호출이 실패하면 ToolApiFailedException(502)
 */
interface BuildInPort {
    /** 배포 브랜치의 최근 빌드, 최신 것부터 limit 개. Job 이 없으면 빈 목록 */
    fun recent(
        app: AppKey,
        limit: Int,
    ): List<BuildSummaryResult>

    /** 빌드를 실행하고 큐 항목 ID 를 준다. Job 이 없으면 BuildNotFoundException */
    fun run(app: AppKey): Long

    /** 큐 항목 상태. 없거나 다른 앱의 것이면 BuildNotFoundException */
    fun queue(
        app: AppKey,
        queueId: Long,
    ): QueueStatusResult

    /** 중단 요청. 빌드가 없으면 BuildNotFoundException */
    fun cancel(
        app: AppKey,
        number: Long,
    )

    /** start 바이트부터의 로그. 빌드가 없으면 BuildNotFoundException */
    fun log(
        app: AppKey,
        number: Long,
        start: Long,
    ): LogChunkResult
}
