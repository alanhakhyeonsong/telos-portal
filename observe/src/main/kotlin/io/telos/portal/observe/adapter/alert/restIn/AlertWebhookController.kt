package io.telos.portal.observe.adapter.alert.restIn

import io.telos.portal.observe.ObserveEnabled
import io.telos.portal.observe.application.port.inbound.alert.AlertIntakeInPort
import io.telos.portal.observe.application.port.inbound.alert.ReceiveAlertsCommand
import io.telos.portal.observe.application.port.inbound.alert.ReceivedAlert
import io.telos.portal.observe.domain.exception.InvalidAlertPayloadException
import io.telos.portal.observe.domain.exception.PayloadTooLargeException
import jakarta.servlet.http.HttpServletRequest
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import tools.jackson.core.JacksonException
import tools.jackson.databind.json.JsonMapper
import java.time.Instant
import java.time.format.DateTimeParseException

/**
 * Alertmanager 웹훅 수신 (기계 API, 계획 portal-observe-mgmt-delivery B3). 인증은 실행 모듈 보안 체인의 출처 토큰(alerting)이다.
 * 본문은 256 KiB 까지만 읽는다(넘으면 413). 저장하면 204 다. 형식이 틀린 알림 한 건은 건너뛰고 나머지를 저장한다
 */
@RestController
@RequestMapping("/hooks/observe")
@ObserveEnabled
class AlertWebhookController(
    private val intake: AlertIntakeInPort,
    private val json: JsonMapper,
) {
    @PostMapping("/alertmanager")
    fun alertmanager(request: HttpServletRequest): ResponseEntity<Void> {
        val body = read(request)
        val parsed =
            try {
                json.readValue(body, AlertmanagerWebhookRequest::class.java)
            } catch (_: JacksonException) {
                throw InvalidAlertPayloadException()
            }
        val alerts = parsed?.alerts ?: throw InvalidAlertPayloadException()
        intake.receive(ReceiveAlertsCommand(alerts.map(::toReceived)))
        return ResponseEntity.noContent().build()
    }

    /** 상한을 넘으면 더 읽지 않고 413. Content-Length 가 있으면 읽기 전에 거른다 */
    private fun read(request: HttpServletRequest): ByteArray {
        if (request.contentLengthLong > LIMIT_BYTES) throw PayloadTooLargeException(LIMIT_BYTES)
        val bytes = request.inputStream.readNBytes(LIMIT_BYTES + 1)
        if (bytes.size > LIMIT_BYTES) throw PayloadTooLargeException(LIMIT_BYTES)
        return bytes
    }

    private fun toReceived(a: AlertmanagerAlertRequest) =
        ReceivedAlert(
            fingerprint = a.fingerprint,
            status = a.status,
            startsAt = instant(a.startsAt),
            endsAt = instant(a.endsAt),
            labels = a.labels.orEmpty(),
            summary = a.annotations?.get(SUMMARY),
        )

    private fun instant(text: String?): Instant? =
        text?.let {
            try {
                Instant.parse(it)
            } catch (_: DateTimeParseException) {
                null
            }
        }

    private companion object {
        const val LIMIT_BYTES = 256 * 1024
        const val SUMMARY = "summary"
    }
}
