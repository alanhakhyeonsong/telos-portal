package io.telos.portal.observe.domain.exception

/**
 * 도메인 예외의 바탕. sealed 라 하위 예외는 같은 패키지에만 둘 수 있고(관례로 이 파일에 둔다), 모듈 예외 처리기(ObserveExceptionHandler)가
 * 오류 코드마다 HTTP 상태를 빠짐없이 정한다. 메시지는 응답 detail 로 나간다. 비밀값·외부 원문·입력 원문을 넣지 않는다
 */
sealed class DomainException(
    val code: ObserveErrorCode,
    message: String,
) : RuntimeException(message)

class InvalidAlertPayloadException : DomainException(ObserveErrorCode.INVALID_ALERT_PAYLOAD, "알림 본문 형식이 아닙니다")

class PayloadTooLargeException(
    limitBytes: Int,
) : DomainException(ObserveErrorCode.PAYLOAD_TOO_LARGE, "알림 본문이 너무 큽니다 (상한 $limitBytes 바이트)")

class InvalidIdentifierException(
    message: String,
) : DomainException(ObserveErrorCode.INVALID_IDENTIFIER, message)

class InvalidTimeRangeException(
    message: String,
) : DomainException(ObserveErrorCode.INVALID_TIME_RANGE, message)

class InvalidFilterException(
    message: String,
) : DomainException(ObserveErrorCode.INVALID_FILTER, message)

class PanelNotFoundException : DomainException(ObserveErrorCode.PANEL_NOT_FOUND, "없는 패널입니다")

class TraceNotFoundException : DomainException(ObserveErrorCode.TRACE_NOT_FOUND, "트레이스를 찾을 수 없습니다")

class DeliveryNotFoundException : DomainException(ObserveErrorCode.DELIVERY_NOT_FOUND, "배포 기록을 찾을 수 없습니다")

class NotDeployedException : DomainException(ObserveErrorCode.NOT_DEPLOYED, "배포 시각이 없는 기록입니다 (배포 전이거나 기록 전에 배포됐습니다)")

/** 메시지는 역할 이름과 HTTP 상태뿐이다 */
class ToolApiFailedException(
    status: Int?,
) : DomainException(ObserveErrorCode.TOOL_API_FAILED, "observability 호출에 실패했습니다" + (status?.let { " (HTTP $it)" } ?: ""))

class ObserveDisabledException : DomainException(ObserveErrorCode.OBSERVE_DISABLED, "관측 조회가 꺼져 있습니다")

class ToolsBusyException : DomainException(ObserveErrorCode.TOOLS_BUSY, "요청이 많아 지금은 처리할 수 없습니다. 잠시 뒤 다시 시도하세요")
