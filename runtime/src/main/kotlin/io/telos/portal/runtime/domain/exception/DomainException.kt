package io.telos.portal.runtime.domain.exception

/**
 * 도메인 예외의 바탕. sealed 라 하위 예외는 같은 패키지에만 둘 수 있고(관례로 이 파일에 둔다), 모듈 예외 처리기(RuntimeExceptionHandler)가
 * 오류 코드마다 HTTP 상태를 빠짐없이 정한다. 메시지는 사용자 응답 detail 로 나간다. 비밀값·외부 원문·입력 원문을 넣지 않는다
 */
sealed class DomainException(
    val code: RuntimeErrorCode,
    message: String,
) : RuntimeException(message)

class InvalidIdentifierException(
    message: String,
) : DomainException(RuntimeErrorCode.INVALID_IDENTIFIER, message)

class EnvironmentNotFoundException : DomainException(RuntimeErrorCode.ENVIRONMENT_NOT_FOUND, "조회할 수 없는 환경입니다")

class PodNotFoundException : DomainException(RuntimeErrorCode.POD_NOT_FOUND, "Pod 를 찾을 수 없습니다")

/** 메시지는 역할 이름과 HTTP 상태뿐이다 */
class ToolApiFailedException(
    status: Int?,
) : DomainException(RuntimeErrorCode.TOOL_API_FAILED, "target-cluster 호출에 실패했습니다" + (status?.let { " (HTTP $it)" } ?: ""))

class ToolsBusyException : DomainException(RuntimeErrorCode.TOOLS_BUSY, "요청이 많아 지금은 처리할 수 없습니다. 잠시 뒤 다시 시도하세요")

class ToolsDisabledException : DomainException(RuntimeErrorCode.TOOLS_DISABLED, "런타임 조회가 꺼져 있습니다")
