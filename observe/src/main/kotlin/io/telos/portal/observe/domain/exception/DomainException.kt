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
