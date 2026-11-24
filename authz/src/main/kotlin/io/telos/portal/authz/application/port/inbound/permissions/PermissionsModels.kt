package io.telos.portal.authz.application.port.inbound.permissions

/** 화면 계산용 권한 (design.md §3.13.5 GET /me/permissions). 보안 통제가 아니다: 인가는 매 요청 다시 판정한다 */
data class PermissionsResult(
    /** 판정에 쓴 정책 revision. 정책을 한 번도 읽지 못했으면 null (모두 거부) */
    val policyRevision: String?,
    /** 제품(메뉴)별 노출 여부 */
    val products: Map<String, Boolean>,
    val resources: List<ResourcePermissionsResult>,
)

data class ResourcePermissionsResult(
    /** 요청한 TRN 원문 */
    val resource: String,
    val allowed: List<String>,
    /** 버튼 비활성 툴팁용. 사유는 담지 않는다 (다른 팀 리소스도 여기로 와서 존재를 알리지 않는다) */
    val denied: List<String>,
)
