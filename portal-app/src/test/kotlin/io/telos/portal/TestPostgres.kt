package io.telos.portal

import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression
import org.springframework.boot.jdbc.autoconfigure.JdbcConnectionDetails
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.boot.testcontainers.service.connection.ServiceConnection
import org.springframework.context.annotation.Bean
import org.testcontainers.postgresql.PostgreSQLContainer
import java.sql.DriverManager
import java.sql.SQLException
import java.util.UUID

/**
 * 포털 DB 시험용 PostgreSQL (로컬 프로필 CNPG 와 같은 18). 컨텍스트마다 하나.
 * - 로컬: Testcontainers (Docker 필요).
 * - CI(Jenkins 빌드 Pod 에는 Docker 가 없다): 환경 변수 TELOS_TEST_POSTGRES_URL 이 있으면 그 서버(빌드 Pod 의 postgres 사이드카)에
 *   컨텍스트마다 새 데이터베이스를 만들어 쓴다. 컨테이너 하나씩과 같은 격리다 (5-5 P7, 파이프라인 services: ['postgres'])
 */
@TestConfiguration(proxyBeanMethods = false)
class TestPostgres {
    @Bean
    @ServiceConnection
    @ConditionalOnExpression("'\${TELOS_TEST_POSTGRES_URL:}' == ''")
    fun postgres(): PostgreSQLContainer = PostgreSQLContainer("postgres:18-alpine")

    @Bean
    @ConditionalOnExpression("'\${TELOS_TEST_POSTGRES_URL:}' != ''")
    fun externalPostgres(): JdbcConnectionDetails {
        val serverUrl = System.getenv(URL_ENV)
        val user = System.getenv(USER_ENV) ?: DEFAULT_USER
        val password = System.getenv(PASSWORD_ENV).orEmpty()
        val database =
            "t_" +
                UUID
                    .randomUUID()
                    .toString()
                    .replace("-", "")
                    .take(DB_SUFFIX)
        connectWithRetry(serverUrl, user, password).use { it.createStatement().execute("CREATE DATABASE $database") }
        val url = serverUrl.substringBeforeLast('/') + "/" + database
        return object : JdbcConnectionDetails {
            override fun getUsername() = user

            override fun getPassword() = password

            override fun getJdbcUrl() = url
        }
    }

    /** 사이드카가 막 떠서 아직 연결을 받지 않을 수 있다 (최대 60초) */
    private fun connectWithRetry(
        url: String,
        user: String,
        password: String,
    ): java.sql.Connection {
        var last: SQLException? = null
        repeat(RETRIES) {
            try {
                return DriverManager.getConnection(url, user, password)
            } catch (e: SQLException) {
                last = e
                Thread.sleep(RETRY_MILLIS)
            }
        }
        throw IllegalStateException("시험 PostgreSQL($url)에 연결하지 못했다", last)
    }

    private companion object {
        const val URL_ENV = "TELOS_TEST_POSTGRES_URL"
        const val USER_ENV = "TELOS_TEST_POSTGRES_USER"
        const val PASSWORD_ENV = "TELOS_TEST_POSTGRES_PASSWORD"
        const val DEFAULT_USER = "postgres"
        const val DB_SUFFIX = 16
        const val RETRIES = 60
        const val RETRY_MILLIS = 1000L
    }
}
