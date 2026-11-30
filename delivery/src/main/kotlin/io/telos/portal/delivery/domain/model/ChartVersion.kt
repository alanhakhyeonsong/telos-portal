package io.telos.portal.delivery.domain.model

/**
 * 표준 앱 차트 버전 (app.yaml chart.version, 정확한 semver). 점진 배포(Rollout, workload.progressive)는 telos-app 0.5.0 부터다 (ADR 0035).
 * 비교는 major·minor·patch 숫자 순서다(0.10.0 > 0.5.0). 사전 릴리스 꼬리표(-rc.1 등)는 비교에서 뺀다
 */
object ChartVersion {
    /** 블루그린·카나리·detach 를 아는 첫 차트 버전 */
    const val PROGRESSIVE_MIN = "0.5.0"

    private val SEMVER = Regex("^(\\d+)\\.(\\d+)\\.(\\d+)(?:[-+][0-9A-Za-z.-]+)?$")

    /** 형식이 semver 가 아니면 null */
    fun parse(value: String): Triple<Int, Int, Int>? {
        val m = SEMVER.matchEntire(value.trim()) ?: return null
        val parts = m.groupValues.drop(1).map { it.toIntOrNull() ?: return null }
        return Triple(parts[0], parts[1], parts[2])
    }

    /** 점진 배포를 지원하면 true. 버전이 없거나 형식이 틀리면 false */
    fun supportsProgressive(value: String?): Boolean {
        val v = value?.let(::parse) ?: return false
        val min = parse(PROGRESSIVE_MIN) ?: return false
        return compareValuesBy(v, min, { it.first }, { it.second }, { it.third }) >= 0
    }
}
