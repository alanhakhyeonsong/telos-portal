package io.telos.portal.authz.domain.exception

/**
 * 도메인 예외의 바탕. sealed 라 하위 예외는 같은 패키지에만 둘 수 있다(관례로 이 파일에 둔다).
 * 메시지는 사용자 응답 detail 로 나간다. 비밀값·외부 도구 응답 원문을 넣지 않는다
 */
sealed class DomainException(
    val code: AuthzErrorCode,
    message: String,
) : RuntimeException(message)

/** 로그인 신원에 필수 값이 없다 (API 는 401) */
class InvalidIdentityException(
    message: String,
) : DomainException(AuthzErrorCode.INVALID_IDENTITY, message)

/** 판정 요청의 리소스·액션·팀 ID 형식이 틀렸다 (API 는 400) */
class InvalidResourceException(
    message: String,
) : DomainException(AuthzErrorCode.INVALID_RESOURCE, message)

/** 정책 원본이 규칙에 맞지 않는다 (적재하지 않고 이전 정책을 유지한다. API 로 나가면 500) */
class InvalidPolicyException(
    message: String,
) : DomainException(AuthzErrorCode.INVALID_POLICY, message)
