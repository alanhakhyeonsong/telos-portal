package io.telos.portal.delivery.domain.model

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import io.telos.portal.delivery.domain.exception.ConnectRequestInvalidException
import io.telos.portal.delivery.domain.exception.InvalidIdentifierException
import org.junit.jupiter.api.Test

/** 저장소 주소 해석과 앱 연결 값 규칙 (차트 앱 40자, 네임스페이스 63자, 비루트 포트) */
class AppConnectionTest {
    @Test
    fun `GitHub SSH, HTTPS, owner name 을 같은 저장소로 읽고 다른 형식은 거부한다`() {
        val expected = GitRepository("o", "web-src")
        GitRepository.parse("git@github.com:o/web-src.git") shouldBe expected
        GitRepository.parse("https://github.com/o/web-src") shouldBe expected
        GitRepository.parse("https://github.com/o/web-src.git/") shouldBe expected
        GitRepository.parse(" o/web-src ") shouldBe expected
        expected.sshUrl() shouldBe "git@github.com:o/web-src.git"
        listOf("https://gitlab.com/o/r", "git@evil.com:o/r.git", "o/r/x", "o/..", "file:///etc/passwd", "o/r;rm").forEach {
            shouldThrow<InvalidIdentifierException> { GitRepository.parse(it) }
        }
    }

    @Test
    fun `앱 이름 40자, 네임스페이스 63자, 환경 하나 이상·중복 없음, 포트 1024 이상을 지킨다`() {
        fun spec(
            tenant: String = "team-a",
            app: String = "web",
            envs: List<String> = listOf("alpha"),
            port: Int = 8080,
        ) = AppConnectionSpec(
            TenantId(tenant),
            AppName(app),
            GitRepository("o", "r"),
            envs.map(::EnvironmentId),
            WorkloadType.SERVICE,
            port,
            true,
        )
        spec(app = "a".repeat(40)).app.value.length shouldBe 40
        shouldThrow<ConnectRequestInvalidException> { spec(app = "a".repeat(41)) }
        // app-<tenant>-<app>: 4 + 25 + 1 + 34 = 64
        shouldThrow<ConnectRequestInvalidException> { spec(tenant = "t".repeat(25), app = "a".repeat(34)) }
        spec(tenant = "t".repeat(25), app = "a".repeat(33))
        shouldThrow<ConnectRequestInvalidException> { spec(envs = emptyList()) }
        shouldThrow<ConnectRequestInvalidException> { spec(envs = listOf("alpha", "alpha")) }
        shouldThrow<ConnectRequestInvalidException> { spec(port = 80) }
        shouldThrow<ConnectRequestInvalidException> { spec(port = 70000) }
    }
}
