package io.telos.portal.delivery.domain.exception

/** 배포 기록 모듈 오류 코드. HTTP 상태는 들어오는 어댑터의 예외 처리기가 정한다 (도메인은 HTTP 를 모른다) */
enum class DeliveryErrorCode {
    /** 테넌트·앱·환경·커밋 SHA·digest 형식이 틀렸다 */
    INVALID_IDENTIFIER,

    /** 그 범위에 그 커밋의 배포 기록이 없다 */
    DELIVERY_NOT_FOUND,

    /** 같은 기록을 동시에 고치는 갱신이 계속 겹쳤다 (다시 시도하면 된다) */
    CONCURRENT_UPDATE,

    /** 도구 이벤트를 받을 수 없다 (주기 조회가 꺼져 도구 연결이 없다) */
    EVENTS_DISABLED,
}
