package io.telos.portal.provisioner.domain.exception

/**
 * 도메인 예외의 바탕. 도메인 예외는 모두 이것을 상속한다 (ArchUnit 규칙).
 * 메시지에 비밀값을 넣지 않는다 (design.md §3.14.1 비밀값 규칙).
 */
abstract class DomainException(
    val code: ProvisionerErrorCode,
    message: String,
) : RuntimeException(message)

class InvalidIdentifierException(
    message: String,
) : DomainException(ProvisionerErrorCode.INVALID_IDENTIFIER, message)

/** 대조 단계 실패. 그 대상의 다음 단계로 가지 않는다 (design.md §3.14.1) */
class ReconcileStepException(
    code: ProvisionerErrorCode,
    message: String,
) : DomainException(code, message)
