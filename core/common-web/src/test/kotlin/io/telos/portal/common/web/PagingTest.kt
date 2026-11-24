package io.telos.portal.common.web

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.util.Base64

/** 목록 요청 규칙 (CLAUDE.md §5-1): limit 경계값과 커서 왕복·변조 */
class PagingTest {
    @Test
    fun `limit 은 없으면 20, 1과 100은 허용, 0과 101은 거부한다`() {
        PageRequests.limit(null) shouldBe 20
        PageRequests.limit(1) shouldBe 1
        PageRequests.limit(100) shouldBe 100
        shouldThrow<InvalidPageRequestException> { PageRequests.limit(0) }
        shouldThrow<InvalidPageRequestException> { PageRequests.limit(101) }
        shouldThrow<InvalidPageRequestException> { PageRequests.limit(-1) }
    }

    @Test
    fun `커서는 값을 그대로 되돌린다`() {
        val raw = Cursors.encode(listOf("1700000000000000", "0b4c6c2e-2f0e-4f7e-9a51-6a7d0c3c1f00"))
        raw.contains('=') shouldBe false
        Cursors.decode(raw, 2) shouldBe listOf("1700000000000000", "0b4c6c2e-2f0e-4f7e-9a51-6a7d0c3c1f00")
    }

    @Test
    fun `base64url 이 아니거나 값 개수가 다르거나 너무 길면 거부한다`() {
        shouldThrow<InvalidPageRequestException> { Cursors.decode("!!!", 2) }
        shouldThrow<InvalidPageRequestException> { Cursors.decode("", 2) }
        shouldThrow<InvalidPageRequestException> { Cursors.decode(Cursors.encode(listOf("a")), 2) }
        val long = Base64.getUrlEncoder().withoutPadding().encodeToString(ByteArray(400))
        shouldThrow<InvalidPageRequestException> { Cursors.decode(long, 2) }
    }

    @Test
    fun `구분자가 든 값은 커서로 만들지 않는다`() {
        shouldThrow<IllegalArgumentException> { Cursors.encode(listOf("a\nb")) }
    }
}
