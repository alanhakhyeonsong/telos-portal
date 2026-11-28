package io.telos.portal.runtime.domain

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import io.telos.portal.runtime.domain.exception.InvalidIdentifierException
import io.telos.portal.runtime.domain.model.AppName
import io.telos.portal.runtime.domain.model.TenantId
import org.junit.jupiter.api.Test

/** 식별자 경계값: 팀 ID 는 42자(ADR 0032), 앱 이름은 RFC 1123 라벨 63자 */
class IdentifiersTest {
    @Test
    fun `팀 ID 는 42자까지 허용하고 43자, 빈 값, 대문자는 거부한다`() {
        TenantId("a".repeat(42)).value.length shouldBe 42
        listOf("a".repeat(43), "", "Team").forEach { shouldThrow<InvalidIdentifierException> { TenantId(it) } }
    }

    @Test
    fun `앱 이름은 63자까지 허용하고 64자는 거부한다`() {
        AppName("a".repeat(63)).value.length shouldBe 63
        shouldThrow<InvalidIdentifierException> { AppName("a".repeat(64)) }
    }
}
