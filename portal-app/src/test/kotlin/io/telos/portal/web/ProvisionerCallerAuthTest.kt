package io.telos.portal.web

import io.fabric8.kubernetes.client.KubernetesClientException
import io.mockk.every
import io.mockk.mockk
import io.telos.portal.common.kubernetes.TokenReviewer
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.autoconfigure.EnableAutoConfiguration
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.context.annotation.Import
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.post
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RestController

/**
 * 클러스터 안 프로비저너의 내부 API 호출자 확인 (계획 provisioner-in-cluster PI-D4). 보안 체인은 실제 것(SecurityConfig)이고
 * TokenReview 만 가짜다. portal-api SA 토큰만 통과하고, 토큰 없음·다른 SA·다른 audience 는 401, TokenReview 실패는 503 이다.
 * 프로비저너 전용 실행(BFF 설정 없음)은 프로브 말고 모두 거부한다
 */
@SpringBootTest(
    classes = [ProvisionerCallerAuthTest.App::class],
    properties = [
        "telos.provisioner.openbao-url=http://127.0.0.1:1",
        "telos.provisioner.admin-api-enabled=true",
        "telos.provisioner.caller-auth.enabled=true",
        "telos.provisioner.caller-auth.allowed-subjects[0]=system:serviceaccount:app-platform-portal-api:portal-api",
        "spring.autoconfigure.exclude=" +
            "org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration," +
            "org.springframework.boot.jdbc.autoconfigure.DataSourceTransactionManagerAutoConfiguration," +
            "org.springframework.boot.jdbc.autoconfigure.JdbcTemplateAutoConfiguration," +
            "org.springframework.boot.flyway.autoconfigure.FlywayAutoConfiguration," +
            "org.springframework.boot.session.jdbc.autoconfigure.JdbcSessionAutoConfiguration," +
            "org.springframework.boot.security.autoconfigure.UserDetailsServiceAutoConfiguration",
    ],
)
@AutoConfigureMockMvc
class ProvisionerCallerAuthTest {
    @Autowired
    lateinit var mvc: MockMvc

    // @SpringBootConfiguration 을 달지 않는다. 같은 패키지의 다른 @SpringBootTest 가 이 클래스를 앱 설정으로 찾는다
    @Configuration(proxyBeanMethods = false)
    @EnableAutoConfiguration
    @Import(SecurityConfig::class, ProblemWriter::class, ApiSecurityProblems::class, Echo::class)
    class App {
        @Bean
        fun tokenReviewer(): TokenReviewer =
            mockk {
                every { close() } returns Unit
                every { authenticatedUser("portal-api-token", "telos-provisioner") } returns
                    "system:serviceaccount:app-platform-portal-api:portal-api"
                every { authenticatedUser("other-sa-token", "telos-provisioner") } returns "system:serviceaccount:team-a:default"
                every { authenticatedUser("openbao-audience-token", "telos-provisioner") } returns null
                every { authenticatedUser("api-down", "telos-provisioner") } throws KubernetesClientException("down")
            }
    }

    @RestController
    class Echo {
        @PostMapping("/internal/provisioner/tenants/team-a")
        fun ok() = mapOf("ok" to true)
    }

    private fun call(token: String?) =
        mvc.post("/internal/provisioner/tenants/team-a") { token?.let { header("Authorization", "Bearer $it") } }

    @Test
    fun `portal-api SA 토큰은 통과한다 (세션·CSRF 없음)`() {
        call("portal-api-token").andExpect {
            status { isOk() }
            jsonPath("$.ok") { value(true) }
            header { doesNotExist("Set-Cookie") }
        }
    }

    @Test
    fun `토큰이 없거나 다른 SA·다른 audience 면 401 UNAUTHENTICATED 다`() {
        listOf(null, "other-sa-token", "openbao-audience-token").forEach { token ->
            call(token).andExpect {
                status { isUnauthorized() }
                content { contentTypeCompatibleWith("application/problem+json") }
                jsonPath("$.code") { value("UNAUTHENTICATED") }
            }
        }
    }

    @Test
    fun `TokenReview 를 묻지 못하면 503 PROVISIONER_UNAVAILABLE 이다`() {
        call("api-down").andExpect {
            status { isServiceUnavailable() }
            jsonPath("$.code") { value("PROVISIONER_UNAVAILABLE") }
        }
    }

    @Test
    fun `프로비저너 전용 실행은 프로브만 열고 나머지는 거부한다`() {
        mvc.get("/healthz").andExpect { status { isOk() } }
        mvc.get("/readyz").andExpect { status { isOk() } }
        mvc.get("/api/me").andExpect { status { isUnauthorized() } }
    }
}
