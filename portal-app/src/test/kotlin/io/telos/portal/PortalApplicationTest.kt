package io.telos.portal

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.context.annotation.Import
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.context.ActiveProfiles

@SpringBootTest
@ActiveProfiles("test")
@Import(TestPostgres::class)
class PortalApplicationTest {
    @Autowired
    lateinit var jdbc: JdbcTemplate

    @Test
    fun `애플리케이션 컨텍스트가 뜨고 Flyway 가 세션 스키마를 만든다`() {
        jdbc.queryForObject("select count(*) from flyway_schema_history where success", Int::class.java) shouldBe 2
        jdbc.queryForObject("select count(*) from spring_session", Int::class.java) shouldBe 0
    }
}
