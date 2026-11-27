package io.telos.portal.delivery.application.port.outbound.cd

/** 팀 빌드 영역(Argo CD Application build-<id>: 네임스페이스 telos-build-<id>, jenkins-casc-<id>)의 상태 */
enum class BuildAreaState {
    /** Synced 이고 Healthy */
    READY,

    /** Application 은 있고 동기화·기동 중이거나 문제가 있다 */
    PROGRESSING,

    /** Application 이 아직 없다(카탈로그 병합 뒤 ApplicationSet 이 만들기 전) */
    MISSING,
}
