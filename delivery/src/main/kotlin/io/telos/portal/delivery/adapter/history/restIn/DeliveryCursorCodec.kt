package io.telos.portal.delivery.adapter.history.restIn

import io.telos.portal.common.web.Cursors
import io.telos.portal.common.web.InvalidPageRequestException
import io.telos.portal.delivery.domain.model.DeliveryCursor
import java.time.Instant
import java.util.UUID

/** 배포 기록 목록 커서 ↔ 바깥 문자열. 값은 처음 본 시각(에포크 마이크로초)과 기록 id 다 */
object DeliveryCursorCodec {
    private const val MICROS_PER_SECOND = 1_000_000L
    private const val NANOS_PER_MICRO = 1_000L
    private const val PARTS = 2

    fun encode(c: DeliveryCursor): String {
        val micros = c.firstSeenAt.epochSecond * MICROS_PER_SECOND + c.firstSeenAt.nano / NANOS_PER_MICRO
        return Cursors.encode(listOf(micros.toString(), c.id.toString()))
    }

    /** 형식이 틀리면 InvalidPageRequestException (400) */
    fun decode(raw: String): DeliveryCursor {
        val (micros, id) = Cursors.decode(raw, PARTS)
        val value = micros.toLongOrNull() ?: throw InvalidPageRequestException(Cursors.INVALID)
        val uuid =
            try {
                UUID.fromString(id)
            } catch (_: IllegalArgumentException) {
                throw InvalidPageRequestException(Cursors.INVALID)
            }
        val at = Instant.ofEpochSecond(Math.floorDiv(value, MICROS_PER_SECOND), Math.floorMod(value, MICROS_PER_SECOND) * NANOS_PER_MICRO)
        return DeliveryCursor(at, uuid)
    }
}
