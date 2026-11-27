package io.telos.portal.observe.adapter.alert.restIn

/**
 * Alertmanager 웹훅 본문 (version 4). 쓰는 필드만 둔다(나머지는 무시한다). 값은 수신 처리에서 검사한다.
 * 형식: https://prometheus.io/docs/alerting/latest/configuration/#webhook_config
 */
data class AlertmanagerWebhookRequest(
    val alerts: List<AlertmanagerAlertRequest>? = null,
)

data class AlertmanagerAlertRequest(
    val status: String? = null,
    val labels: Map<String, String>? = null,
    val annotations: Map<String, String>? = null,
    val startsAt: String? = null,
    val endsAt: String? = null,
    val fingerprint: String? = null,
)
