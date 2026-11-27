package io.telos.portal.authz.adapter.common.web

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import io.telos.portal.authz.domain.exception.EnvironmentNotFoundException
import io.telos.portal.authz.domain.exception.InvalidResourceException
import io.telos.portal.authz.domain.model.EnvironmentStages
import org.junit.jupiter.api.Test

class ResourceNamesTest {
    private val names = ResourceNames(EnvironmentStages.of(mapOf("mgmt-kr1" to "mgmt", "alpha-kr1" to "alpha")))

    @Test
    fun `대상 환경 리소스는 CLUSTER_ID 를 논리 환경으로 바꾼다`() {
        names.app("alpha-kr1", "team-a", "web") shouldBe "trn:telos:alpha:team-a:app/web"
        names.app("mgmt-kr1", "platform", "portal-web") shouldBe "trn:telos:mgmt:platform:app/portal-web"
    }

    @Test
    fun `대응표에 없는 환경은 404 예외, 목록용은 null`() {
        shouldThrow<EnvironmentNotFoundException> { names.app("beta-kr1", "team-a", "web") }
        names.appOrNull("beta-kr1", "team-a", "web") shouldBe null
        // 논리 환경 이름을 그대로 넣어도 대응표 키가 아니면 없는 환경이다(경로는 CLUSTER_ID 다)
        names.appOrNull("alpha", "team-a", "web") shouldBe null
    }

    @Test
    fun `Management 리소스는 클러스터 ID 와 관계없이 mgmt 다`() {
        names.managementApp("team-a", "web") shouldBe "trn:telos:mgmt:team-a:app/web"
        names.managementIam("team-a", "members") shouldBe "trn:telos:mgmt:team-a:iam/members"
        names.platform("tenants") shouldBe "trn:telos:mgmt:*:platform/tenants"
    }

    @Test
    fun `형식이 틀린 값은 TRN 으로 만들지 않는다`() {
        shouldThrow<InvalidResourceException> { names.managementApp("Team_A", "web") }
    }

    @Test
    fun `화면용 대응표를 그대로 준다`() {
        names.environments() shouldBe mapOf("alpha-kr1" to "alpha", "mgmt-kr1" to "mgmt")
    }
}
