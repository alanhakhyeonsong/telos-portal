package io.telos.portal.delivery.domain.exception

/** 배포 기록 모듈 오류 코드. HTTP 상태는 들어오는 어댑터의 예외 처리기가 정한다 (도메인은 HTTP 를 모른다) */
enum class DeliveryErrorCode {
    /** 테넌트·앱·환경·커밋 SHA·digest 형식이 틀렸다 */
    INVALID_IDENTIFIER,

    /** 그 범위에 그 커밋의 배포 기록이 없다 */
    DELIVERY_NOT_FOUND,

    /** 같은 기록을 동시에 고치는 갱신이 계속 겹쳤다 (다시 시도하면 된다) */
    CONCURRENT_UPDATE,

    /** 빌드 Job 이나 빌드가 없다 (그 앱의 CI Job 이 아직 없거나, 보존 기간이 지나 지워졌다) */
    BUILD_NOT_FOUND,

    /** 하위 도구 호출이 실패했다 (역할 이름으로 알린다, 원문은 로그) */
    TOOL_API_FAILED,

    /** 동시 로그 스트림 상한에 닿았다 (잠시 뒤 다시) */
    TOOLS_BUSY,

    /** 도구 연결이 꺼져 있다 (주기 조회 설정이 없다). 도구 이벤트 수신, 앱 목록처럼 도구를 읽는 기능을 쓸 수 없다 */
    TOOLS_DISABLED,
}
