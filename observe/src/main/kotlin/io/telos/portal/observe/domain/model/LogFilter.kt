package io.telos.portal.observe.domain.model

import io.telos.portal.observe.domain.exception.InvalidFilterException

/**
 * 로그 검색 조건 (계획 portal-observe-mgmt-delivery C-7). 범위 라벨은 서버가 붙이고 사용자 값은 이스케이프한 문자열 값으로만 들어간다.
 * 수준은 Loki detected_level(2026-11-27 실측: JSON 로그의 level 을 소문자로 둔다), Pod·traceId 는 structured metadata 다
 */
@ConsistentCopyVisibility
data class LogFilter private constructor(
    val pod: PodName?,
    val level: String?,
    val keyword: String?,
    val traceId: TraceId?,
) {
    /** LogQL. 스트림 선택 {cluster, namespace} 뒤에 structured metadata 필터와 줄 필터 */
    fun logql(scope: ObserveScope): String =
        buildString {
            append("{").append(Panel.selector(scope)).append("}")
            pod?.let { append(" | pod=").append(quote(it.value)) }
            traceId?.let { append(" | trace_id=").append(quote(it.value)) }
            level?.let { append(" | detected_level=").append(quote(it)) }
            keyword?.let { append(" |= ").append(quote(it)) }
        }

    companion object {
        const val KEYWORD_MAX = 200
        val LEVELS = setOf("trace", "debug", "info", "warn", "error", "fatal")

        fun of(
            pod: String?,
            level: String?,
            keyword: String?,
            traceId: String?,
        ): LogFilter {
            val lvl = level?.lowercase()?.takeIf { it.isNotEmpty() }
            if (lvl != null && lvl !in LEVELS) throw InvalidFilterException("수준은 ${LEVELS.joinToString()} 중 하나입니다")
            val q = keyword?.takeIf { it.isNotEmpty() }
            if (q != null && q.length > KEYWORD_MAX) throw InvalidFilterException("키워드는 ${KEYWORD_MAX}자까지입니다")
            if (q != null && q.any { it.isISOControl() }) throw InvalidFilterException("키워드에 제어 문자를 쓸 수 없습니다")
            return LogFilter(pod?.takeIf { it.isNotEmpty() }?.let(::PodName), lvl, q, traceId?.takeIf { it.isNotEmpty() }?.let(::TraceId))
        }

        /** LogQL 큰따옴표 문자열 (역슬래시·큰따옴표 이스케이프). 제어 문자는 of 에서 거부했다 */
        fun quote(value: String): String = "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\""
    }
}
