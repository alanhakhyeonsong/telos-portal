package io.telos.portal.observe.domain.model

import java.time.Instant

/** 알림 상태 (Alertmanager status) */
enum class AlertStatus { FIRING, RESOLVED }

/**
 * Alertmanager 알림 하나의 식별자: fingerprint(라벨 집합의 해시, 16진수 16자) + startsAt.
 * 같은 라벨의 알림이 해소된 뒤 다시 울리면 startsAt 이 달라 다른 알림이다. 재전송·해소 통지는 같은 키로 덮어쓴다(멱등)
 */
@ConsistentCopyVisibility
data class AlertKey private constructor(
    val fingerprint: String,
    val startsAt: Instant,
) {
    companion object {
        private val FINGERPRINT = Regex("^[0-9a-f]{16}$")

        /** 형식이 틀리면 null (그 알림만 건너뛴다) */
        fun of(
            fingerprint: String?,
            startsAt: Instant?,
        ): AlertKey? =
            if (fingerprint != null &&
                startsAt != null &&
                FINGERPRINT.matches(fingerprint)
            ) {
                AlertKey(fingerprint, startsAt)
            } else {
                null
            }
    }
}

/**
 * 저장하는 알림 (계획 portal-observe-mgmt-delivery B3). 라벨은 허용 목록만, annotations 은 summary 만 남긴다.
 * 범위: namespace 가 app-<tenant>-<app> 이면 그 앱의 알림이고, 화면은 앱 네임스페이스와 같은 값으로 고른다(조회 때 정확히 비교한다,
 * 팀·앱 이름에 '-' 가 있어 수신 때 나누지 않는다). 그 밖은 플랫폼 알림이다. cluster 는 환경 ID(CLUSTER_ID)다
 */
@ConsistentCopyVisibility
data class Alert private constructor(
    val key: AlertKey,
    val status: AlertStatus,
    /** 해소 시각. 울리는 중이면 null */
    val endsAt: Instant?,
    val alertname: String,
    val severity: String?,
    val cluster: String?,
    val namespace: String?,
    val job: String?,
    val pod: String?,
    val summary: String?,
) {
    companion object {
        const val NAME_MAX = 200
        const val LABEL_MAX = 253
        const val SUMMARY_MAX = 1000

        /** Alertmanager 는 울리는 중인 알림의 endsAt 을 0001-01-01 로 보낸다 */
        private val UNSET = Instant.parse("0001-01-02T00:00:00Z")

        /**
         * 받은 값으로 만든다. 식별자·alertname 이 없거나 형식이 틀리면 null(그 알림만 건너뛴다).
         * 긴 값은 자른다(저장 칼럼 길이). 라벨 원문은 이 함수 밖으로 나가지 않는다
         */
        @Suppress("LongParameterList")
        fun of(
            key: AlertKey?,
            status: String?,
            endsAt: Instant?,
            labels: Map<String, String>,
            summary: String?,
        ): Alert? {
            key ?: return null
            val state = AlertStatus.entries.firstOrNull { it.name.equals(status, ignoreCase = true) } ?: return null
            val name = labels["alertname"]?.takeIf { it.isNotBlank() } ?: return null
            return Alert(
                key = key,
                status = state,
                endsAt = endsAt?.takeIf { it.isAfter(UNSET) },
                alertname = name.take(NAME_MAX),
                severity = labels["severity"]?.take(LABEL_MAX),
                cluster = labels["cluster"]?.take(LABEL_MAX),
                namespace = labels["namespace"]?.take(LABEL_MAX),
                job = labels["job"]?.take(LABEL_MAX),
                pod = labels["pod"]?.take(LABEL_MAX),
                summary = summary?.take(SUMMARY_MAX),
            )
        }
    }
}
