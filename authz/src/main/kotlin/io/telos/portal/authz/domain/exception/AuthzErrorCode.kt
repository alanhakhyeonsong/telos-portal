package io.telos.portal.authz.domain.exception

/** 인가 모듈 오류 코드. HTTP 상태는 들어오는 어댑터의 예외 처리기가 정한다 (도메인은 HTTP 를 모른다) */
enum class AuthzErrorCode {
    /** 로그인 신원에 필수 값(subject, 사용자 이름)이 없다 */
    INVALID_IDENTITY,

    /** 판정 요청의 리소스(TRN)나 액션 형식이 틀렸다 */
    INVALID_RESOURCE,

    /** 정책 원본이 규칙에 맞지 않는다 */
    INVALID_POLICY,

    /** 자기 팀 리소스인데 허용하는 정책이 없다 (명시적 거부, 일치 없음, 정책 미적재) */
    ACCESS_DENIED,

    /** 환경(CLUSTER_ID)이 논리 환경 대응표에 없다 (ADR 0031). 조회 대상이 아닌 환경과 같게 404 */
    ENVIRONMENT_NOT_FOUND,

    /** 다른 팀 리소스다. 존재를 알리지 않도록 없는 것과 같게 답한다 (design.md §3.13.5) */
    NOT_FOUND,
}
