package io.telos.portal.delivery.adapter.platform.restIn

/**
 * 팀 등록 요청 (API 계약 POST /api/platform/tenants). 빠진 값도 받아 유스케이스가 필드별 오류(400 VALIDATION_FAILED)로 답한다.
 * targetClusters 를 비우면 테넌트 파일에 deploy 를 쓰지 않는다(프로필의 대상 클러스터 전부). reason 은 필수(앞뒤 공백을 뺀 1~500자)이고 PR 본문과 감사 기록에 들어간다
 */
data class RegistrationRequest(
    val id: String? = null,
    val displayName: String? = null,
    val quotaPreset: String? = null,
    val targetClusters: List<String>? = null,
    val gitopsRepository: Boolean? = null,
    val teamAdmins: List<String>? = null,
    val reason: String? = null,
)
