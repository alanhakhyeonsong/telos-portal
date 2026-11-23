package io.telos.portal.provisioner.domain.exception

/** 프로비저너 오류 코드 (design.md §3.14.1). 어댑터가 응답 상태로 바꾼다. */
enum class ProvisionerErrorCode {
    INVALID_IDENTIFIER,
    TENANT_NOT_FOUND,
    APP_OWNER_MISMATCH,
    BUILD_NAMESPACE_NOT_READY,
    SCM_APP_NOT_INSTALLED,
    BRANCH_NOT_PROTECTED,

    /** 도구 API 실패 (HTTP 상태만 남긴다) */
    TOOL_API_FAILED,
}
