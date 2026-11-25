package io.telos.portal.web

import io.kotest.matchers.shouldBe
import io.telos.portal.provisioner.ProvisionerAdminApiEnabled
import org.junit.jupiter.api.Test
import org.springframework.boot.test.context.runner.ApplicationContextRunner
import org.springframework.context.annotation.Configuration

/**
 * 인증 없는 관리 API 는 make provision 실행(프로비저너 + admin-api-enabled)에서만 열린다.
 * 포털 BFF 와 함께 프로비저너를 켠 실행(portal-dev-<프로필>,provisioner)은 openbao-url 이 있어도 닫힌다 (5-5 P5g)
 */
class ProvisionerAdminApiEnabledTest {
    @Configuration(proxyBeanMethods = false)
    @ProvisionerAdminApiEnabled
    class Marker

    private val runner = ApplicationContextRunner().withUserConfiguration(Marker::class.java)

    private fun opened(vararg props: String): Boolean {
        var result = false
        runner.withPropertyValues(*props).run { result = it.getBeansOfType(Marker::class.java).isNotEmpty() }
        return result
    }

    @Test
    fun `프로비저너와 admin-api-enabled 가 함께 있어야 열린다`() {
        opened("telos.provisioner.openbao-url=http://127.0.0.1:1", "telos.provisioner.admin-api-enabled=true") shouldBe true
        opened("telos.provisioner.openbao-url=http://127.0.0.1:1") shouldBe false
        opened("telos.provisioner.admin-api-enabled=true") shouldBe false
        opened() shouldBe false
    }
}
