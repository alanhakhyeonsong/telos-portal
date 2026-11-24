package io.telos.portal.delivery.application.port.inbound.platform

/**
 * 운영 > 테넌트 목록 (5-5 P5g, design.md §3.13.5 운영 영역). 원본은 GitOps 도구의 테넌트 프로젝트 tenant-<id> 다
 * (telos-gitops 의 tenants 디렉토리 테넌트 파일마다 ApplicationSet 이 만든다). 포털 조회 계정으로 읽어 프로비저너 없이도 돈다
 */
interface ListTenantsInPort {
    /** 팀 ID 순. 도구 호출이 실패하면 ToolApiFailedException */
    fun tenants(): List<TenantOverview>
}
