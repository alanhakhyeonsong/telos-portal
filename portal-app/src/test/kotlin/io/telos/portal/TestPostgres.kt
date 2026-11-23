package io.telos.portal

import org.springframework.boot.test.context.TestConfiguration
import org.springframework.boot.testcontainers.service.connection.ServiceConnection
import org.springframework.context.annotation.Bean
import org.testcontainers.postgresql.PostgreSQLContainer

/** 포털 DB 시험용 PostgreSQL (로컬 프로필 CNPG 와 같은 18). 컨텍스트마다 하나 */
@TestConfiguration(proxyBeanMethods = false)
class TestPostgres {
    @Bean
    @ServiceConnection
    fun postgres(): PostgreSQLContainer = PostgreSQLContainer("postgres:18-alpine")
}
