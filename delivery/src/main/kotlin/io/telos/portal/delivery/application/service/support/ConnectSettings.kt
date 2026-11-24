package io.telos.portal.delivery.application.service.support

/** 저장소 연결 설정. chartVersion 은 새 앱 app.yaml 의 표준 앱 차트 버전(정확한 값)이다 */
data class ConnectSettings(
    val chartVersion: String,
) {
    init {
        require(SEMVER.matches(chartVersion)) { "표준 앱 차트 버전은 정확한 SemVer 여야 한다: $chartVersion" }
    }

    private companion object {
        val SEMVER = Regex("^\\d+\\.\\d+\\.\\d+$")
    }
}
