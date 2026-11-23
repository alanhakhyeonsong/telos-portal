package io.telos.portal.authz.domain.exception

/** 도메인 예외의 바탕. 도메인 예외는 모두 이것을 상속한다 (ArchUnit 규칙). 메시지에 비밀값을 넣지 않는다. */
abstract class DomainException(
    val code: AuthzErrorCode,
    message: String,
) : RuntimeException(message)

class InvalidIdentityException(
    message: String,
) : DomainException(AuthzErrorCode.INVALID_IDENTITY, message)

/** 판정 요청의 리소스·액션 형식이 틀렸다 (API 는 400) */
class InvalidResourceException(
    message: String,
) : DomainException(AuthzErrorCode.INVALID_RESOURCE, message)

/** 정책 원본이 규칙에 맞지 않는다 (적재하지 않고 이전 정책을 유지한다) */
class InvalidPolicyException(
    message: String,
) : DomainException(AuthzErrorCode.INVALID_POLICY, message)
