package io.telos.portal.delivery.domain.exception

import io.telos.portal.delivery.domain.model.FieldViolation

/**
 * 도메인 예외의 바탕. sealed 라 하위 예외는 같은 패키지에만 둘 수 있고(관례로 이 파일에 둔다), 모듈 예외 처리기(DeliveryExceptionHandler)가
 * 오류 코드마다 HTTP 상태를 빠짐없이 정한다 (ArchUnit 규칙, CLAUDE.md §5-1).
 * 메시지는 사용자 응답 detail 로 나간다. 비밀값·외부 도구 응답 원문·입력값 원문을 넣지 않는다
 */
sealed class DomainException(
    val code: DeliveryErrorCode,
    message: String,
    cause: Throwable? = null,
) : RuntimeException(message, cause)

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

/**
 * 하위 도구 호출 실패 (API 는 502). 메시지는 역할 이름과 HTTP 상태뿐이다.
 * cause 는 도구 클라이언트 예외(메서드·경로·상태)를 로그 요약(ToolFailures.summary)에 남기려고 둔다. 응답에는 나가지 않는다
 */
class ToolApiFailedException(
    role: String,
    status: Int?,
    cause: Throwable? = null,
) : DomainException(DeliveryErrorCode.TOOL_API_FAILED, "$role 호출에 실패했습니다" + (status?.let { " (HTTP $it)" } ?: ""), cause)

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

/** 저장소 연결 요청 값이 규칙에 맞지 않는다 (API 는 400) */
class ConnectRequestInvalidException(
    message: String,
) : DomainException(DeliveryErrorCode.CONNECT_REQUEST_INVALID, message)

/** 앱이 이미 있다 (API 는 409) */
class AppAlreadyConnectedException : DomainException(DeliveryErrorCode.APP_ALREADY_CONNECTED, "이 팀에 같은 이름의 앱이 이미 있습니다")

/** 연결 PR 이 열려 있다 (API 는 409) */
class ConnectInProgressException : DomainException(DeliveryErrorCode.CONNECT_IN_PROGRESS, "이 앱의 연결 PR 이 이미 열려 있습니다. 병합하거나 닫은 뒤 다시 요청하세요")

/** 팀 GitOps 저장소가 없다 (API 는 409) */
class GitOpsRepositoryMissingException :
    DomainException(DeliveryErrorCode.GITOPS_REPOSITORY_MISSING, "팀의 GitOps 저장소가 아직 없습니다. 플랫폼 운영자에게 테넌트 등록을 요청하세요")

/** 연결 요청도 앱도 없다 (API 는 404) */
class ConnectionNotFoundException : DomainException(DeliveryErrorCode.CONNECTION_NOT_FOUND, "이 앱의 저장소 연결 요청이 없습니다")

/** 팀 등록 입력이 규칙에 맞지 않는다 (API 는 400, 필드별 오류는 violations) */
class TenantRegistrationInvalidException(
    val violations: List<FieldViolation>,
) : DomainException(DeliveryErrorCode.VALIDATION_FAILED, "입력 값이 규칙에 맞지 않습니다")

/** 이미 등록된 팀이다 (API 는 409) */
class TenantExistsException : DomainException(DeliveryErrorCode.TENANT_EXISTS, "이미 등록된 팀입니다")

/** 등록 PR 이 열려 있다 (API 는 409, 본문에 PR 주소) */
class RegistrationInProgressException(
    val pullRequestUrl: String,
) : DomainException(DeliveryErrorCode.REGISTRATION_IN_PROGRESS, "이 팀의 등록 PR 이 이미 열려 있습니다. 병합하거나 닫은 뒤 다시 요청하세요")

/** 다른 팀 ID 와 접두가 겹친다 (API 는 409). conflictingTenant 는 이미 검증된 팀 ID 다 */
class TenantIdConflictException(
    val conflictingTenant: String,
) : DomainException(
        DeliveryErrorCode.TENANT_ID_CONFLICT,
        "팀 ID 가 다른 팀 $conflictingTenant 와 접두로 겹칩니다. 한쪽이 다른 쪽 + '-' 로 시작하면 앱 네임스페이스가 섞입니다",
    )

/** 예약된 팀 ID 다 (API 는 409) */
class TenantIdReservedException : DomainException(DeliveryErrorCode.TENANT_ID_RESERVED, "예약된 팀 ID 입니다 (platform, telos- 로 시작하는 이름)")

/** 포털 App 이 카탈로그 저장소에 없다 (API 는 503) */
class CatalogWriteUnavailableException :
    DomainException(
        DeliveryErrorCode.CATALOG_WRITE_UNAVAILABLE,
        "포털 GitHub App 이 플랫폼 카탈로그 저장소에 설치되어 있지 않아 등록 PR 을 열 수 없습니다. 플랫폼 운영 설정을 확인하세요",
    )

/** GitHub 호출 실패 (API 는 502). 메시지는 역할 이름과 HTTP 상태뿐이다 */
class ScmApiFailedException(
    status: Int?,
) : DomainException(DeliveryErrorCode.SCM_API_FAILED, "source-control 호출에 실패했습니다" + (status?.let { " (HTTP $it)" } ?: ""))

/** 카탈로그에도 등록 PR 에도 없는 팀이다 (API 는 404) */
class TenantNotFoundException : DomainException(DeliveryErrorCode.TENANT_NOT_FOUND, "등록되지 않은 팀입니다")
