package io.telos.portal.observe.domain.exception

/** 관측 연계 모듈 오류 코드. HTTP 상태는 들어오는 어댑터의 예외 처리기가 정한다 (계획 portal-observe-mgmt-delivery observe API 설계) */
enum class ObserveErrorCode {
    /** 알림 본문이 JSON 이 아니거나 필수 필드(alerts)가 없다 */
    INVALID_ALERT_PAYLOAD,

    /** 알림 본문이 크기 상한을 넘는다 */
    PAYLOAD_TOO_LARGE,

    /** 팀·앱·환경·Pod·커밋 이름 형식이 틀렸다 */
    INVALID_IDENTIFIER,

    /** 기간 역전, 7일 초과, 보관(30일) 밖 */
    INVALID_TIME_RANGE,

    /** 키워드 길이 초과, 잘못된 수준·traceId·window */
    INVALID_FILTER,

    /** 없는 패널 */
    PANEL_NOT_FOUND,

    /** 범위 안 스팬이 없는 트레이스 */
    TRACE_NOT_FOUND,

    /** 없는 배포 기록 */
    DELIVERY_NOT_FOUND,

    /** 배포 기록에 배포 시각이 없다 */
    NOT_DEPLOYED,

    /** 관측 백엔드 호출 실패 */
    TOOL_API_FAILED,

    /** 관측 조회가 꺼져 있다 (백엔드 주소 설정이 없다) */
    OBSERVE_DISABLED,

    /** 관측 백엔드 동시 조회 상한 */
    TOOLS_BUSY,
}
