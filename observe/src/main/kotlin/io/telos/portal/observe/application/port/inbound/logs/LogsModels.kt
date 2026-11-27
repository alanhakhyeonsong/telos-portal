package io.telos.portal.observe.application.port.inbound.logs

import io.telos.portal.observe.domain.model.LogFilter
import io.telos.portal.observe.domain.model.ObserveScope
import io.telos.portal.observe.domain.model.TimeRange

data class LogSearchQuery(
    val scope: ObserveScope,
    val range: TimeRange,
    val filter: LogFilter,
    /** 1~500 (들어오는 어댑터가 검사) */
    val limit: Int,
    /** 앞 쪽 마지막 줄의 시각(나노초). 그보다 앞선 줄부터 */
    val beforeNanos: Long?,
)

data class LogLine(
    val timestampNanos: Long,
    val pod: String?,
    val container: String?,
    val level: String?,
    val traceId: String?,
    val message: String,
    /** 줄 길이 상한(8 KiB)에서 잘렸는지 */
    val truncated: Boolean,
)

data class LogPage(
    val lines: List<LogLine>,
    /** 다음 쪽 커서(마지막 줄 시각, 나노초). 마지막 쪽이면 null */
    val nextBeforeNanos: Long?,
)
