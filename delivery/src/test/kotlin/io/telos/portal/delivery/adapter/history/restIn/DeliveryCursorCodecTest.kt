package io.telos.portal.delivery.adapter.history.restIn

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import io.telos.portal.common.web.Cursors
import io.telos.portal.common.web.InvalidPageRequestException
import io.telos.portal.delivery.domain.model.DeliveryCursor
import org.junit.jupiter.api.Test
import java.time.Instant
import java.util.UUID

class DeliveryCursorCodecTest {
    @Test
    fun `마이크로초 시각과 id 를 그대로 되돌린다`() {
        val c = DeliveryCursor(Instant.parse("2026-11-24T01:02:03.123456Z"), UUID.randomUUID())
        DeliveryCursorCodec.decode(DeliveryCursorCodec.encode(c)) shouldBe c
        val epoch = DeliveryCursor(Instant.parse("1969-12-31T23:59:59.999999Z"), UUID.randomUUID())
        DeliveryCursorCodec.decode(DeliveryCursorCodec.encode(epoch)) shouldBe epoch
    }

    @Test
    fun `값이 숫자나 UUID 가 아니면 400 으로 거부한다`() {
        shouldThrow<InvalidPageRequestException> { DeliveryCursorCodec.decode(Cursors.encode(listOf("x", UUID.randomUUID().toString()))) }
        shouldThrow<InvalidPageRequestException> { DeliveryCursorCodec.decode(Cursors.encode(listOf("1", "not-uuid"))) }
        shouldThrow<InvalidPageRequestException> { DeliveryCursorCodec.decode("garbage") }
    }
}
