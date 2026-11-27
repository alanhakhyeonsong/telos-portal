package io.telos.portal.common.web

/** 입력 칸 하나의 오류 (problem+json errors 항목). field 는 요청 본문의 필드 경로(예: teamAdmins[1]) */
data class FieldProblem(
    val field: String,
    val message: String,
)
