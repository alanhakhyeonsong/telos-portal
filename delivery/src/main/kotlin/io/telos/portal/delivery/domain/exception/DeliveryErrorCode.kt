package io.telos.portal.delivery.domain.exception

/** 배포 기록 모듈 오류 코드. HTTP 상태는 들어오는 어댑터의 예외 처리기가 정한다 (도메인은 HTTP 를 모른다) */
enum class DeliveryErrorCode {
    /** 테넌트·앱·환경·커밋 SHA·digest 형식이 틀렸다 */
    INVALID_IDENTIFIER,

    /** 그 범위에 그 커밋의 배포 기록이 없다 */
    DELIVERY_NOT_FOUND,

    /** 같은 기록을 동시에 고치는 갱신이 계속 겹쳤다 (다시 시도하면 된다) */
    CONCURRENT_UPDATE,

    /** 빌드 Job 이나 빌드가 없다 (그 앱의 CI Job 이 아직 없거나, 보존 기간이 지나 지워졌다) */
    BUILD_NOT_FOUND,

    /** 하위 도구 호출이 실패했다 (역할 이름으로 알린다, 원문은 로그) */
    TOOL_API_FAILED,

    /** 동시 로그 스트림 상한에 닿았다 (잠시 뒤 다시) */
    TOOLS_BUSY,

    /** GitOps 도구에 그 앱·환경이 없다 */
    APP_NOT_FOUND,

    /** 되돌릴 이전 배포가 없다(지정한 커밋이 이전 배포가 아니거나, 그 배포의 이미지 값 파일이 없다) */
    NO_ROLLBACK_TARGET,

    /** 롤백하는 사이 GitOps 저장소의 값 파일이 바뀌었다(다시 시도한다) */
    ROLLBACK_CONFLICT,

    /** 저장소 연결 요청 값이 규칙에 맞지 않는다(이름 길이, 팀에 없는 환경, 포트 범위) */
    CONNECT_REQUEST_INVALID,

    /** 테넌트 GitOps 저장소에 그 앱이 이미 있다 */
    APP_ALREADY_CONNECTED,

    /** 같은 앱의 연결 PR 이 열려 있다 */
    CONNECT_IN_PROGRESS,

    /** 팀의 GitOps 저장소가 아직 없다(테넌트 등록 전) */
    GITOPS_REPOSITORY_MISSING,

    /** 그 앱의 연결 요청(PR)도 앱 정의도 없다 */
    CONNECTION_NOT_FOUND,

    /** 도구 연결이 꺼져 있다 (주기 조회 설정이 없다). 도구 이벤트 수신, 앱 목록처럼 도구를 읽는 기능을 쓸 수 없다 */
    TOOLS_DISABLED,

    /** 팀 등록 입력이 테넌트 파일 스키마 규칙에 맞지 않는다(필드별 오류를 함께 준다) */
    VALIDATION_FAILED,

    /** 플랫폼 카탈로그 main 에 그 팀의 테넌트 파일(또는 바인딩 파일)이 이미 있다 */
    TENANT_EXISTS,

    /** 같은 팀 ID 의 등록 PR 이 열려 있다 */
    REGISTRATION_IN_PROGRESS,

    /** 다른 팀 ID 와 접두가 겹친다(한쪽이 다른 쪽 + '-' 로 시작한다, ADR 0008) */
    TENANT_ID_CONFLICT,

    /** 예약된 팀 ID 다(platform, telos- 접두사) */
    TENANT_ID_RESERVED,

    /** 포털 GitHub App 이 플랫폼 카탈로그 저장소에 설치되어 있지 않아 PR 을 열 수 없다 */
    CATALOG_WRITE_UNAVAILABLE,

    /** 소스 관리(GitHub) 호출이 실패했다. 부분 생성된 브랜치는 지웠다 */
    SCM_API_FAILED,

    /** 카탈로그에도 없고 등록 PR 도 없는 팀이다 */
    TENANT_NOT_FOUND,

    /** 점진 배포 요청 값(동작, 전략, 프리셋)이 허용 값이 아니다 */
    ROLLOUT_REQUEST_INVALID,

    /** 지금 Rollout 상태에서는 그 동작을 할 수 없다(현재 phase 를 메시지에, ADR 0035) */
    ROLLOUT_STATE_CONFLICT,

    /** Rollout 이 진행 중(Paused·Progressing)이라 배포 전략을 바꿀 수 없다 */
    ROLLOUT_IN_PROGRESS,

    /** 점진 → 롤링 전환 전에 안정 버전이 아닌 ReplicaSet 의 Pod 가 아직 남아 있다(정리 지연 중, 보통 30초) */
    ROLLOUT_SCALE_DOWN_PENDING,

    /** 앱 워크로드 종류가 그 전략을 지원하지 않는다(블루그린·카나리는 service 만) */
    STRATEGY_NOT_SUPPORTED,

    /** 앱의 표준 앱 차트 버전이 점진 배포를 지원하지 않는다(telos-app 0.5.0 미만, app.yaml chart.version) */
    CHART_VERSION_UNSUPPORTED,
}
