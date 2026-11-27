package io.telos.portal.delivery.application.port.outbound.catalog

import io.telos.portal.delivery.domain.model.TenantId

/**
 * 플랫폼 카탈로그(telos-gitops) 읽기와 팀 등록 PR (source-control 역할, 포털 GitHub App, ADR 0032).
 * 포털은 이 저장소에 PR 만 연다: 브랜치는 portal/register-tenant-<id>, 파일은 tenants/<id>.yaml 과 iam/bindings/<id>.yaml 뿐이고
 * 기본 브랜치(main)에 직접 커밋하거나 병합하지 않는다(구현이 검사한다).
 * accessible 밖의 메서드는 포털 App 이 설치되지 않았거나 도구 호출이 실패하면 ToolApiException 이다
 */
interface PlatformCatalogOutPort {
    /** 포털 App 이 카탈로그 저장소에 설치되어 있으면 true. 조회가 실패하면 ToolApiException */
    fun accessible(): Boolean

    /** main 의 tenants 디렉토리 테넌트 파일 이름에서 얻은 팀 ID (이름 순). 형식이 틀린 이름은 뺀다 */
    fun tenantIds(): List<TenantId>

    /** 테넌트 파일. branch 가 null 이면 main 이다. 파일이 없으면 null */
    fun tenant(
        tenant: TenantId,
        branch: String?,
    ): CatalogTenant?

    /** main 에 tenants/<id>.yaml 이나 iam/bindings/<id>.yaml 이 있으면 true */
    fun registered(tenant: TenantId): Boolean

    /** 바인딩 파일에서 team-admin 역할을 받은 사용자 이름. branch 가 null 이면 main 이다. 파일이 없으면 빈 목록 */
    fun teamAdmins(
        tenant: TenantId,
        branch: String?,
    ): List<String>

    /** main 으로 가는 열린 PR 중 브랜치가 branchPrefix 로 시작하는 것 */
    fun openProposals(branchPrefix: String): List<CatalogProposal>

    /** 그 브랜치에서 연 가장 최근 PR(열림·병합·닫힘). 없으면 null */
    fun latestProposal(branch: String): CatalogProposal?

    /** 등록 브랜치를 지운다. 없으면 false. portal/ 밖의 브랜치면 IllegalArgumentException */
    fun deleteBranch(branch: String): Boolean

    /**
     * main 위에 files 를 커밋 하나로 만든 새 브랜치와 main 으로 가는 PR 을 연다. PR 을 만들지 못하면 만든 브랜치를 지우고 예외를 다시 던진다.
     * 브랜치 이름·파일 경로가 허용 목록 밖이면 IllegalArgumentException(코드 오류)
     */
    fun propose(
        branch: String,
        files: Map<String, String>,
        title: String,
        body: String,
    ): CatalogProposal
}
