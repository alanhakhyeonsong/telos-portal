package io.telos.portal.observe.application.port.outbound.alert

import io.telos.portal.observe.domain.model.Alert
import io.telos.portal.observe.domain.model.AlertStatus
import java.time.Instant

/** 알림 저장소 (포털 DB observe_alert) */
interface AlertStoreOutPort {
    /** 키(fingerprint, startsAt)로 넣거나 덮어쓴다. receivedAt 은 마지막으로 받은 시각이다. 처리한 행 수 */
    fun upsert(
        alerts: List<Alert>,
        receivedAt: Instant,
    ): Int

    /** 마지막으로 받은 시각이 cutoff 보다 앞선 알림을 지운다. 지운 수 */
    fun purge(cutoff: Instant): Int

    /** 조건에 맞는 알림, 최신 startsAt 순(같으면 fingerprint 역순). limit 개까지 */
    fun list(query: AlertListQuery): List<Alert>
}

/**
 * 알림 목록 조건. namespace 가 있으면 그 네임스페이스(앱 알림)만, platformOnly 면 앱 네임스페이스(app-*)가 아닌 것만.
 * from·to 는 startsAt 기준이 아니라 "그 구간에 울리고 있었는지"(startsAt < to, endsAt 없거나 > from)다
 */
data class AlertListQuery(
    val cluster: String?,
    val namespace: String?,
    val platformOnly: Boolean,
    val status: AlertStatus?,
    val from: Instant?,
    val to: Instant?,
    val limit: Int,
    val after: AlertCursor?,
)

/** 목록 위치: 마지막 행의 startsAt·fingerprint */
data class AlertCursor(
    val startsAt: Instant,
    val fingerprint: String,
)
