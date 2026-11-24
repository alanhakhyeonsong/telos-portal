package io.telos.portal.delivery.domain.exception

/**
 * 도메인 예외의 바탕. sealed 라 하위 예외는 같은 패키지에만 둘 수 있고(관례로 이 파일에 둔다), 모듈 예외 처리기(DeliveryExceptionHandler)가
 * 오류 코드마다 HTTP 상태를 빠짐없이 정한다 (ArchUnit 규칙, CLAUDE.md §5-1).
 * 메시지는 사용자 응답 detail 로 나간다. 비밀값·외부 도구 응답 원문·입력값 원문을 넣지 않는다
 */
sealed class DomainException(
    val code: DeliveryErrorCode,
    message: String,
) : RuntimeException(message)

/** 식별자 형식이 틀렸다 (API 는 400) */
class InvalidIdentifierException(
    message: String,
) : DomainException(DeliveryErrorCode.INVALID_IDENTIFIER, message)

/** 배포 기록이 없다 (API 는 404) */
class DeliveryNotFoundException : DomainException(DeliveryErrorCode.DELIVERY_NOT_FOUND, "배포 기록이 없습니다")

/** 동시 갱신이 재시도 횟수 안에 풀리지 않았다 (API 는 409) */
class ConcurrentUpdateException : DomainException(DeliveryErrorCode.CONCURRENT_UPDATE, "배포 기록을 동시에 고치는 요청이 겹쳤습니다")

/** 도구 연결(주기 조회 설정)이 꺼져 그 기능을 처리할 수 없다 (API 는 503) */
class ToolsDisabledException : DomainException(DeliveryErrorCode.TOOLS_DISABLED, "도구 연결이 꺼져 있습니다")

/** 빌드 Job 이나 빌드가 없다 (API 는 404) */
class BuildNotFoundException : DomainException(DeliveryErrorCode.BUILD_NOT_FOUND, "빌드를 찾을 수 없습니다")

/** 하위 도구 호출 실패 (API 는 502). 메시지는 역할 이름과 HTTP 상태뿐이다 */
class ToolApiFailedException(
    role: String,
    status: Int?,
) : DomainException(DeliveryErrorCode.TOOL_API_FAILED, "$role 호출에 실패했습니다" + (status?.let { " (HTTP $it)" } ?: ""))

/** 동시 처리 상한 (API 는 503) */
class ToolsBusyException : DomainException(DeliveryErrorCode.TOOLS_BUSY, "요청이 많아 지금은 처리할 수 없습니다. 잠시 뒤 다시 시도하세요")

/** GitOps 도구에 그 앱·환경이 없다 (API 는 404) */
class AppNotFoundException : DomainException(DeliveryErrorCode.APP_NOT_FOUND, "앱을 찾을 수 없습니다")

/** 되돌릴 이전 배포가 없다 (API 는 409) */
class NoRollbackTargetException(
    message: String,
) : DomainException(DeliveryErrorCode.NO_ROLLBACK_TARGET, message)

/** 롤백 중 값 파일이 바뀌었다 (API 는 409) */
class RollbackConflictException : DomainException(DeliveryErrorCode.ROLLBACK_CONFLICT, "다른 변경과 겹쳤습니다. 화면을 새로 고친 뒤 다시 시도하세요")
