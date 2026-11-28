package io.telos.portal.delivery.domain.model

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import io.telos.portal.delivery.domain.exception.InvalidIdentifierException
import org.junit.jupiter.api.Test

/** 식별자 경계값 (CLAUDE.md §7: 63·64자, 빈 값, 잘못된 문자) */
class IdentifiersTest {
    @Test
    fun `라벨은 63자(팀 ID 는 42자)까지 허용하고 넘는 길이, 빈 값, 대문자, 하이픈 시작은 거부한다`() {
        TenantId("a".repeat(42)).value.length shouldBe 42
        AppName("a".repeat(63)).value.length shouldBe 63
        AppName("web-1").value shouldBe "web-1"
        EnvironmentId("alpha").value shouldBe "alpha"
        shouldThrow<InvalidIdentifierException> { TenantId("a".repeat(43)) }
        shouldThrow<InvalidIdentifierException> { AppName("a".repeat(64)) }
        shouldThrow<InvalidIdentifierException> { AppName("") }
        shouldThrow<InvalidIdentifierException> { AppName("Web") }
        shouldThrow<InvalidIdentifierException> { EnvironmentId("-alpha") }
        shouldThrow<InvalidIdentifierException> { TenantId("team:a") }
    }

    @Test
    fun `커밋 SHA 는 소문자 16진수 40자만, digest 는 sha256 64자만 허용한다`() {
        CommitSha("0123456789abcdef0123456789abcdef01234567").value.length shouldBe 40
        shouldThrow<InvalidIdentifierException> { CommitSha("a".repeat(39)) }
        shouldThrow<InvalidIdentifierException> { CommitSha("a".repeat(41)) }
        shouldThrow<InvalidIdentifierException> { CommitSha("A".repeat(40)) }
        ImageDigest("sha256:" + "0".repeat(64))
        shouldThrow<InvalidIdentifierException> { ImageDigest("sha256:" + "0".repeat(63)) }
        shouldThrow<InvalidIdentifierException> { ImageDigest("sha512:" + "0".repeat(64)) }
    }

    @Test
    fun `오류 메시지에 입력 원문을 싣지 않는다`() {
        val e = shouldThrow<InvalidIdentifierException> { TenantId("<script>") }
        e.message shouldBe "테넌트 ID 형식이 아닙니다 (길이 8)"
    }
}
