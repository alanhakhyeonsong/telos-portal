package io.telos.portal.common.web

/** 목록 요청의 limit 규칙 (CLAUDE.md §5-1): 기본 20, 최대 100, 범위 밖은 400 INVALID_PAGE_REQUEST */
object PageRequests {
    const val DEFAULT_LIMIT = 20
    const val MAX_LIMIT = 100

    /** 값이 없으면 기본값, 1~100 이면 그대로, 그 밖이면 InvalidPageRequestException */
    fun limit(raw: Int?): Int {
        val limit = raw ?: return DEFAULT_LIMIT
        if (limit !in 1..MAX_LIMIT) throw InvalidPageRequestException("limit 은 1 이상 $MAX_LIMIT 이하여야 합니다")
        return limit
    }
}
