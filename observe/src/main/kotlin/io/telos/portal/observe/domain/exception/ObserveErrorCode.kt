package io.telos.portal.observe.domain.exception

/** 관측 연계 모듈 오류 코드. HTTP 상태는 들어오는 어댑터의 예외 처리기가 정한다 */
enum class ObserveErrorCode {
    /** 알림 본문이 JSON 이 아니거나 필수 필드(alerts)가 없다 */
    INVALID_ALERT_PAYLOAD,

    /** 알림 본문이 크기 상한을 넘는다 */
    PAYLOAD_TOO_LARGE,
}
