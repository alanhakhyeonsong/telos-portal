package io.telos.portal.provisioner.domain.exception

/**
 * 도메인 예외의 바탕. sealed 라 하위 예외는 같은 패키지에만 둘 수 있고(관례로 이 파일에 둔다), 모듈 예외 처리기(ProvisionerExceptionHandler)가
 * 오류 코드마다 HTTP 상태를 빠짐없이 정한다 (ArchUnit 규칙, CLAUDE.md §5-1).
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

/** 원하는 상태 원본(Git 카탈로그)의 파일이 규칙에 맞지 않는다. 요청 탓이 아니라 서버 쪽 데이터 오류다 (API 는 500) */
class CatalogInvalidException(
    message: String,
) : DomainException(ProvisionerErrorCode.CATALOG_INVALID, message)

/** 대조 단계 실패. 그 대상의 다음 단계로 가지 않는다 (design.md §3.14.1) */
class ReconcileStepException(
    code: ProvisionerErrorCode,
    message: String,
) : DomainException(code, message)

/** 프로비저너가 꺼진 실행에서 대조를 요청했다 (API 는 503) */
class ProvisionerDisabledException :
    DomainException(ProvisionerErrorCode.PROVISIONER_DISABLED, "프로비저너가 켜져 있지 않아 대조를 실행할 수 없습니다. 플랫폼 운영자에게 요청하세요")

/** 다른 대조 적용이 끝나지 않았다 (API 는 409). 드라이런은 막지 않는다 */
class ReconcileInProgressException : DomainException(ProvisionerErrorCode.RECONCILE_IN_PROGRESS, "다른 대조 적용이 진행 중입니다. 끝난 뒤 다시 요청하세요")
