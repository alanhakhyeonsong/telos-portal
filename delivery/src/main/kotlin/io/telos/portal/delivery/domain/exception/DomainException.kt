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

/** 주기 조회(도구 연결)가 꺼져 이벤트를 처리할 수 없다 (API 는 503) */
class EventsDisabledException : DomainException(DeliveryErrorCode.EVENTS_DISABLED, "배포 이벤트 수신이 꺼져 있습니다")
