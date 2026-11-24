package io.telos.portal.common.web

/**
 * 포털 API 목록 응답 (CLAUDE.md §5-1, ADR 0023). 커서 방식이고 봉투 없이 이 모양 그대로 준다.
 * items 는 비어도 빈 배열이다. 마지막 쪽이면 nextCursor 가 null 이다. 커서는 서버만 해석하는 불투명 문자열이다
 */
data class CursorPage<T>(
    val items: List<T>,
    val nextCursor: String?,
)
