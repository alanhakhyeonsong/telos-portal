package io.telos.portal.delivery.application.port.inbound.platform

/**
 * 팀(테넌트) 등록 (design.md §3.11.3 팀 등록, ADR 0032). 포털은 플랫폼 카탈로그(telos-gitops)에 PR 만 열고 병합은 사람이 한다.
 * 상태는 저장하지 않는다(계획 TR-D2). 감사는 인가 판정 기록(AccessGuard)과 요청 로그다
 */
interface TenantRegistrationInPort {
    /** 등록 폼 선택지 (쿼터 프리셋, 배포 대상 클러스터, ID 상한) */
    fun options(): RegistrationOptions

    /**
     * 등록 PR 을 연다. 입력 규칙 위반은 TenantRegistrationInvalidException(필드별), 예약 ID 는 TenantIdReservedException,
     * 포털 App 미설치는 CatalogWriteUnavailableException, 이미 있으면 TenantExistsException, 등록 PR 이 열려 있으면
     * RegistrationInProgressException, 접두 충돌은 TenantIdConflictException, GitHub 실패는 ScmApiFailedException(만든 브랜치는 지운다)
     */
    fun register(command: RegisterTenantCommand): RegistrationReceipt
}
