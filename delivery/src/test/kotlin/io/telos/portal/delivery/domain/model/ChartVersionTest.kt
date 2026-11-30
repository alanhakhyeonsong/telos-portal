package io.telos.portal.delivery.domain.model

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

/** 표준 앱 차트 버전 비교 (점진 배포는 0.5.0 부터, ADR 0035) */
class ChartVersionTest {
    @Test
    fun `semver 숫자 순서로 비교한다 (0점10점0 은 0점5점0 보다 크다)`() {
        listOf("0.5.0", "0.5.1", "0.10.0", "1.0.0", "0.5.0-rc.1").forEach { ChartVersion.supportsProgressive(it) shouldBe true }
        listOf("0.4.0", "0.4.99", "0.1.0").forEach { ChartVersion.supportsProgressive(it) shouldBe false }
    }

    @Test
    fun `없거나 semver 가 아니면 지원하지 않는 것으로 본다`() {
        listOf(null, "", "0.5", "v0.5.0", "latest", "0.5.x").forEach { ChartVersion.supportsProgressive(it) shouldBe false }
    }
}
