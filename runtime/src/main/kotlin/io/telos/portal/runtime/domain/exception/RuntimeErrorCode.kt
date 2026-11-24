package io.telos.portal.runtime.domain.exception

/** 런타임 조회 모듈 오류 코드. HTTP 상태는 들어오는 어댑터의 예외 처리기가 정한다 */
enum class RuntimeErrorCode {
    /** 팀·앱·환경·Pod·컨테이너 이름 형식이 틀렸다 */
    INVALID_IDENTIFIER,

    /** 포털이 조회할 수 없는 환경이다 (대상 클러스터 연결이 없다) */
    ENVIRONMENT_NOT_FOUND,

    /** 앱 네임스페이스에 그 Pod 가 없다 */
    POD_NOT_FOUND,

    /** 대상 클러스터 API 호출이 실패했다 */
    TOOL_API_FAILED,

    /** 동시 로그 스트림 상한 */
    TOOLS_BUSY,

    /** 런타임 조회가 꺼져 있다 (대상 클러스터 연결 설정이 없다) */
    TOOLS_DISABLED,
}
