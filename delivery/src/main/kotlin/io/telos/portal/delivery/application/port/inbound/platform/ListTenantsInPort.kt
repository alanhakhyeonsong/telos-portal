package io.telos.portal.delivery.application.port.inbound.platform

/**
 * 운영 > 테넌트 목록 (5-5 P5g, design.md §3.13.5 운영 영역, 계획 portal-tenant-registration TR-D7).
 * 원본은 플랫폼 카탈로그 main 의 tenants 디렉토리 테넌트 파일, 열린 등록 PR(portal/register-tenant-<id>), GitOps 도구의 테넌트 프로젝트 tenant-<id> 의 합이다.
 * 카탈로그는 포털 GitHub App, 프로젝트·앱·빌드 영역은 포털 조회 계정으로 읽어 프로비저너 없이도 돈다
 */
interface ListTenantsInPort {
    /**
     * 팀 ID 순. GitOps 도구 호출이 실패하면 ToolApiFailedException.
     * 카탈로그를 읽지 못하면(App 미설치, GitHub 실패) 실패시키지 않고 프로젝트 행만 catalogAvailable=false 로 준다
     */
    fun tenants(): TenantList
}
