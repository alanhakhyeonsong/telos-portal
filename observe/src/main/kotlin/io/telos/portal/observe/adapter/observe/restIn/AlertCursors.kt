package io.telos.portal.observe.adapter.observe.restIn

import io.telos.portal.common.web.Cursors
import io.telos.portal.common.web.InvalidPageRequestException
import io.telos.portal.observe.application.port.outbound.alert.AlertCursor
import io.telos.portal.observe.domain.exception.InvalidFilterException
import io.telos.portal.observe.domain.model.AlertStatus
import java.time.Instant
import java.time.format.DateTimeParseException

/** 알림 목록 요청 값: 커서 (startsAt, fingerprint, 바깥 표현은 공통 Cursors)와 state 필터 */
object AlertCursors {
    /** FIRING·RESOLVED. 없으면 null, 그 밖은 INVALID_FILTER */
    fun status(state: String?): AlertStatus? =
        state?.let { s ->
            AlertStatus.entries.firstOrNull { it.name == s }
                ?: throw InvalidFilterException("state 는 FIRING, RESOLVED 중 하나입니다")
        }

    private val FINGERPRINT = Regex("^[0-9a-f]{16}$")

    fun encode(c: AlertCursor): String = Cursors.encode(listOf(c.startsAt.toString(), c.fingerprint))

    fun decode(raw: String?): AlertCursor? {
        raw ?: return null
        val (at, fp) = Cursors.decode(raw, 2)
        val startsAt =
            try {
                Instant.parse(at)
            } catch (_: DateTimeParseException) {
                throw InvalidPageRequestException(Cursors.INVALID)
            }
        if (!FINGERPRINT.matches(fp)) throw InvalidPageRequestException(Cursors.INVALID)
        return AlertCursor(startsAt, fp)
    }
}
