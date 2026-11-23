package io.telos.portal.authz.domain.exception

/** 도메인 예외의 바탕. 도메인 예외는 모두 이것을 상속한다 (ArchUnit 규칙). 메시지에 비밀값을 넣지 않는다. */
abstract class DomainException(
    val code: AuthzErrorCode,
    message: String,
) : RuntimeException(message)

class InvalidIdentityException(
    message: String,
) : DomainException(AuthzErrorCode.INVALID_IDENTITY, message)
