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
        // 마이그레이션 개수는 고정하지 않는다(도메인 모듈이 테이블을 더할 때마다 늘어난다). 실패한 것이 없어야 한다
        jdbc.queryForObject("select count(*) from flyway_schema_history where not success", Int::class.java) shouldBe 0
        jdbc.queryForObject("select count(*) from spring_session", Int::class.java) shouldBe 0
    }
}
