package io.telos.portal.authz.domain.exception

/**
 * 도메인 예외의 바탕. sealed 라 하위 예외는 같은 패키지에만 둘 수 있고(관례로 이 파일에 둔다), 모듈 예외 처리기(AuthzExceptionHandler)가
 * 오류 코드마다 HTTP 상태를 빠짐없이 정한다 (ArchUnit 규칙, CLAUDE.md §5-1).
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

/** 자기 팀 리소스에 대한 요청을 정책이 허용하지 않는다 (API 는 403). 메시지는 고정 문구다(일치 정책·사유를 알리지 않는다) */
class ForbiddenResourceException : DomainException(AuthzErrorCode.ACCESS_DENIED, "이 작업을 할 권한이 없습니다")

/** 다른 팀 리소스다 (API 는 404). 없는 리소스와 같은 문구로 답한다 */
class ResourceNotFoundException : DomainException(AuthzErrorCode.NOT_FOUND, "리소스를 찾을 수 없습니다")

/** 환경(CLUSTER_ID)이 논리 환경 대응표에 없어 TRN 을 만들 수 없다 (API 는 404, ADR 0031) */
class EnvironmentNotFoundException : DomainException(AuthzErrorCode.ENVIRONMENT_NOT_FOUND, "환경을 찾을 수 없습니다")
