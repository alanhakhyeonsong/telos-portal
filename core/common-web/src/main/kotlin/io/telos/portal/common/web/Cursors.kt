package io.telos.portal.common.web

import java.util.Base64

/**
 * 목록 커서의 바깥 표현 (CLAUDE.md §5-1). 정렬 키 값 몇 개를 base64url 로 묶은 불투명 문자열이다.
 * 커서는 서명하지 않는다: 목록의 범위(팀·앱)는 경로에서 오고 인가도 경로로 판정하므로, 커서를 바꿔도 다른 범위를 읽을 수 없다.
 * 각 값의 형식 검사는 커서를 쓰는 모듈이 한다
 */
object Cursors {
    private const val SEPARATOR = '\n'
    private const val MAX_LENGTH = 512
    private val encoder = Base64.getUrlEncoder().withoutPadding()
    private val decoder = Base64.getUrlDecoder()

    fun encode(parts: List<String>): String {
        require(parts.isNotEmpty() && parts.none { SEPARATOR in it }) { "커서 값에 구분자를 쓸 수 없다" }
        return encoder.encodeToString(parts.joinToString(SEPARATOR.toString()).toByteArray(Charsets.UTF_8))
    }

    /** 값이 size 개가 아니거나 base64url 이 아니면 InvalidPageRequestException */
    fun decode(
        raw: String,
        size: Int,
    ): List<String> {
        val text =
            try {
                if (raw.isEmpty() || raw.length > MAX_LENGTH) null else String(decoder.decode(raw), Charsets.UTF_8)
            } catch (_: IllegalArgumentException) {
                null
            }
        val parts = text?.split(SEPARATOR)
        if (parts == null || parts.size != size) throw InvalidPageRequestException(INVALID)
        return parts
    }

    const val INVALID = "cursor 값이 올바르지 않습니다"
}
