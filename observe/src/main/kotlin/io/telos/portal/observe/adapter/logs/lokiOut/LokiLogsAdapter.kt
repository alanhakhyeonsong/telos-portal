package io.telos.portal.observe.adapter.logs.lokiOut

import io.telos.portal.common.loki.LokiClient
import io.telos.portal.observe.ObserveQueryEnabled
import io.telos.portal.observe.adapter.common.support.BackendCalls
import io.telos.portal.observe.application.port.outbound.logs.LogRecord
import io.telos.portal.observe.application.port.outbound.logs.LogsOutPort
import org.springframework.stereotype.Component
import tools.jackson.core.JacksonException
import tools.jackson.databind.json.JsonMapper

/**
 * Loki 조회. 줄이 JSON(표준 앱 차트 LOG_FORMAT=json, Spring Boot logstash)이고 message 필드가 있으면 그 값을 보이고, 아니면 줄 그대로다.
 * 라벨은 스트림 라벨과 structured metadata(pod, trace_id, detected_level)를 합친다 (2026-11-27 실측)
 */
@Component
@ObserveQueryEnabled
class LokiLogsAdapter(
    private val client: LokiClient,
) : LogsOutPort {
    private val calls = BackendCalls()
    private val json = JsonMapper()

    override fun query(
        logql: String,
        startNanos: Long,
        endNanos: Long,
        limit: Int,
    ): List<LogRecord> =
        calls.call { client.queryRange(logql, startNanos, endNanos, limit, backward = true) }.map { e ->
            LogRecord(e.timestampNanos, message(e.line), e.stream + e.metadata)
        }

    private fun message(line: String): String {
        if (!line.startsWith("{")) return line
        return try {
            json
                .readTree(line)
                .get(MESSAGE)
                ?.takeIf { it.isString }
                ?.asString() ?: line
        } catch (_: JacksonException) {
            line
        }
    }

    private companion object {
        const val MESSAGE = "message"
    }
}
