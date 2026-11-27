package io.telos.portal.provisioner.domain.model

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import io.telos.portal.provisioner.domain.exception.InvalidIdentifierException
import io.telos.portal.provisioner.domain.exception.ProvisionerErrorCode
import org.junit.jupiter.api.Test

class IdentifiersTest {
    @Test
    fun `RFC 1123 라벨이면 테넌트 ID 가 된다`() {
        TenantId("team-sample").value shouldBe "team-sample"
        TenantId("a").value shouldBe "a"
    }

    @Test
    fun `대문자·밑줄·앞뒤 하이픈·빈 값은 거부한다`() {
        listOf("Team", "team_a", "-team", "team-", "", "팀").forEach { bad ->
            val e = shouldThrow<InvalidIdentifierException> { TenantId(bad) }
            e.code shouldBe ProvisionerErrorCode.INVALID_IDENTIFIER
        }
    }

    @Test
    fun `테넌트 ID 길이 경계는 42자다 (빌드 네임스페이스 차트 제한)`() {
        TenantId("a".repeat(42)).value.length shouldBe 42
        shouldThrow<InvalidIdentifierException> { TenantId("a".repeat(43)) }
    }

    @Test
    fun `앱 이름 길이 경계는 63자다`() {
        AppName("a".repeat(63)).value.length shouldBe 63
        shouldThrow<InvalidIdentifierException> { AppName("a".repeat(64)) }
    }

    @Test
    fun `앱 네임스페이스는 app-tenant-app 이고 합친 길이도 63자 이하여야 한다`() {
        appNamespace(TenantId("team-sample"), AppName("sample-app")) shouldBe "app-team-sample-sample-app"
        // "app-" 4 + 테넌트 29 + "-" 1 + 앱 29 = 63
        appNamespace(TenantId("t".repeat(29)), AppName("a".repeat(29))).length shouldBe 63
        shouldThrow<InvalidIdentifierException> { appNamespace(TenantId("t".repeat(30)), AppName("a".repeat(29))) }
    }
}
