package io.telos.portal.provisioner.domain.exception

/** 프로비저너 오류 코드 (design.md §3.14.1). 어댑터가 응답 상태로 바꾼다. */
enum class ProvisionerErrorCode {
    INVALID_IDENTIFIER,

    /** 원하는 상태 원본(테넌트 파일, 앱 app.yaml)의 이름·id 가 규칙에 맞지 않는다 */
    CATALOG_INVALID,
    TENANT_NOT_FOUND,
    APP_OWNER_MISMATCH,
    BUILD_NAMESPACE_NOT_READY,
    SCM_APP_NOT_INSTALLED,
    BRANCH_NOT_PROTECTED,

    /** CI 엔진의 테넌트 폴더·cloud 조각(build-namespace 차트)이 아직 없다 */
    CI_ENGINE_NOT_READY,

    /** app.yaml source.repo 가 허용 형식이 아니다 (CI 조각 스크립트에 들어가는 값) */
    SOURCE_REPOSITORY_INVALID,

    /** 이 포털 실행에 프로비저너가 켜져 있지 않다(머신 신원 설정 없음). 대조를 요청할 수 없다 */
    PROVISIONER_DISABLED,

    /** 프로비저너가 있어야 하는데 닿지 않는다(원격 호출, 신원, 적용 잠금 확인 실패). 잠시 뒤 다시 하거나 로컬 실행으로 전환한다 */
    PROVISIONER_UNAVAILABLE,

    /** 다른 대조 적용이 진행 중이다 (적용은 한 번에 하나, 로컬 실행·클러스터 안 실행이 같은 Lease 를 쓴다) */
    RECONCILE_IN_PROGRESS,

    /** 도구 API 실패 (HTTP 상태만 남긴다) */
    TOOL_API_FAILED,
}
