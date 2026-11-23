package io.telos.portal.authz.domain.exception

enum class AuthzErrorCode {
    /** 로그인 신원에 필수 값(subject, 사용자 이름)이 없다 */
    INVALID_IDENTITY,
}
