package io.telos.portal.delivery.application.service.support

import io.telos.portal.delivery.domain.model.EnvironmentId

/**
 * 주기 조회 설정 값 (adapter/common/config 가 만든다). 비밀값이 아니다.
 * ciEnvironment: CI 가 자동 배포하는 환경(로컬 프로필 alpha). 빌드 관찰은 이 환경의 기록에만 넣는다. ciBranch: 배포 브랜치.
 * buildWindow: 앱마다 읽는 최근 빌드 수. supersedeWindow: 대체 판정에서 읽는 최근 기록 수
 */
data class PollSettings(
    val ciEnvironment: EnvironmentId,
    val ciBranch: String = DEFAULT_CI_BRANCH,
    val buildWindow: Int = DEFAULT_BUILD_WINDOW,
    val supersedeWindow: Int = DEFAULT_SUPERSEDE_WINDOW,
) {
    private companion object {
        const val DEFAULT_CI_BRANCH = "main"
        const val DEFAULT_BUILD_WINDOW = 10
        const val DEFAULT_SUPERSEDE_WINDOW = 20
    }
}
