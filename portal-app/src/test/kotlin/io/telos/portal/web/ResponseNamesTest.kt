package io.telos.portal.web

import io.kotest.matchers.ints.shouldBeGreaterThan
import io.kotest.matchers.maps.shouldBeEmpty
import org.junit.jupiter.api.Test
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider
import org.springframework.core.type.filter.RegexPatternTypeFilter
import java.util.regex.Pattern

/**
 * API 응답 타입(*Response)의 클래스 이름은 모듈 전체에서 겹치지 않는다.
 * OpenAPI 문서는 스키마 이름을 클래스 단순 이름으로 정해서, 이름이 같으면 한 스키마로 합쳐지고 FE 생성 타입이 다른 응답의 필드를 갖는다.
 * 2026-11-27 배포 기록 상세가 이미지 탭의 ImageResponse(tags)를 따라가 화면이 깨졌다 (DeliveryImageResponse 로 나눔)
 */
class ResponseNamesTest {
    @Test
    fun `응답 타입 이름이 모듈 사이에서 겹치지 않는다`() {
        val scanner = ClassPathScanningCandidateComponentProvider(false)
        scanner.addIncludeFilter(RegexPatternTypeFilter(Pattern.compile(".*\\.restIn\\.[A-Za-z]+Response")))
        val names = scanner.findCandidateComponents("io.telos.portal").mapNotNull { it.beanClassName }
        names.size shouldBeGreaterThan MIN_EXPECTED
        names
            .groupBy { it.substringAfterLast('.') }
            .filterValues { it.size > 1 }
            .shouldBeEmpty()
    }

    private companion object {
        /** 스캔이 비어 시험이 거짓으로 통과하지 않게 */
        const val MIN_EXPECTED = 10
    }
}
