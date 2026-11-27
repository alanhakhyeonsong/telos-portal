package io.telos.portal.observe.application.service

import io.telos.portal.observe.ObserveQueryEnabled
import io.telos.portal.observe.application.port.inbound.logs.LogLine
import io.telos.portal.observe.application.port.inbound.logs.LogPage
import io.telos.portal.observe.application.port.inbound.logs.LogSearchQuery
import io.telos.portal.observe.application.port.inbound.logs.ObserveLogsInPort
import io.telos.portal.observe.application.port.outbound.logs.LogRecord
import io.telos.portal.observe.application.port.outbound.logs.LogsOutPort
import org.springframework.stereotype.Service
import java.time.Instant

/**
 * 앱 로그 검색: 최신순, 하나 더 읽어 다음 쪽을 판정한다. 커서는 마지막 줄 시각(나노초)이고 다음 쪽은 그보다 앞선 줄이다
 * (같은 나노초의 줄이 쪽 경계에 걸리면 뒤 줄이 빠질 수 있다. Loki 시각 정밀도가 나노초라 드물다)
 */
@Service
@ObserveQueryEnabled
class ObserveLogsUseCase(
    private val logs: LogsOutPort,
) : ObserveLogsInPort {
    override fun search(query: LogSearchQuery): LogPage {
        val start = nanos(query.range.requestedFrom)
        // 커서는 요청 기간 끝을 넘지 못한다 (기간 상한 7일을 커서로 늘리지 못하게)
        val end = minOf(query.beforeNanos ?: Long.MAX_VALUE, nanos(query.range.requestedTo))
        if (end <= start) return LogPage(emptyList(), null)
        val records =
            logs
                .query(query.filter.logql(query.scope), start, end, query.limit + 1)
                .filter { it.timestampNanos < end }
        val page = records.take(query.limit)
        val next = if (records.size > query.limit) page.lastOrNull()?.timestampNanos else null
        return LogPage(page.map(::toLine), next)
    }

    private fun toLine(r: LogRecord): LogLine {
        val truncated = r.message.length > MESSAGE_MAX
        return LogLine(
            timestampNanos = r.timestampNanos,
            pod = r.labels["pod"],
            container = r.labels["container"],
            level = r.labels["detected_level"],
            traceId = r.labels["trace_id"],
            message = if (truncated) r.message.take(MESSAGE_MAX) else r.message,
            truncated = truncated,
        )
    }

    private fun nanos(at: Instant): Long = at.epochSecond * NANOS + at.nano

    private companion object {
        /** 줄 길이 상한 8 KiB (문자 수) */
        const val MESSAGE_MAX = 8 * 1024
        const val NANOS = 1_000_000_000L
    }
}
