package io.telos.portal.provisioner.domain.exception

/**
 * 도메인 예외의 바탕. sealed 라 하위 예외는 같은 패키지에만 둘 수 있다(관례로 이 파일에 둔다).
 * 메시지에 비밀값과 외부 도구 응답 원문을 넣지 않는다 (design.md §3.14.1 비밀값 규칙)
 */
sealed class DomainException(
    val code: ProvisionerErrorCode,
    message: String,
) : RuntimeException(message)

/** 테넌트 ID·앱 이름 형식이 틀렸다 (API 는 400) */
class InvalidIdentifierException(
    message: String,
) : DomainException(ProvisionerErrorCode.INVALID_IDENTIFIER, message)

/** 대조 단계 실패. 그 대상의 다음 단계로 가지 않는다 (design.md §3.14.1) */
class ReconcileStepException(
    code: ProvisionerErrorCode,
    message: String,
) : DomainException(code, message)
