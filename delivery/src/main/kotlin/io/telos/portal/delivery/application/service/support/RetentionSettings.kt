package io.telos.portal.delivery.application.service.support

/** 배포 기록 보관 (adapter/common/config 가 만든다). months 가 지난 기록을 지우되 앱·환경마다 최근 DEPLOYED keepDeployed 개는 남긴다 */
data class RetentionSettings(
    val months: Long = DEFAULT_MONTHS,
    val keepDeployed: Int = DEFAULT_KEEP_DEPLOYED,
) {
    init {
        require(months >= 1 && keepDeployed >= 1) { "보관 설정 범위 밖이다" }
    }

    private companion object {
        const val DEFAULT_MONTHS = 12L
        const val DEFAULT_KEEP_DEPLOYED = 10
    }
}
