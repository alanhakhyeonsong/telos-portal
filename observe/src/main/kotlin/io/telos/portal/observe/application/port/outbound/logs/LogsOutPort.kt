package io.telos.portal.observe.application.port.outbound.logs

/** 로그 저장소 조회 (Loki). 질의문은 도메인(LogFilter)이 만든다 */
interface LogsOutPort {
    /** [startNanos, endNanos) 구간의 최신순 줄. 실패는 ToolApiFailedException, 동시 상한은 ToolsBusyException */
    fun query(
        logql: String,
        startNanos: Long,
        endNanos: Long,
        limit: Int,
    ): List<LogRecord>
}
