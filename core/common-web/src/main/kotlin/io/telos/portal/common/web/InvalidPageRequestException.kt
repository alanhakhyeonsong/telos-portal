package io.telos.portal.common.web

/**
 * 목록 요청의 limit·cursor 가 규칙에 맞지 않는다. 실행 모듈의 공통 처리기가 400 INVALID_PAGE_REQUEST 로 답한다.
 * 메시지는 사용자 응답 detail 로 나간다(입력값 원문을 넣지 않는다)
 */
class InvalidPageRequestException(
    message: String,
) : RuntimeException(message) {
    companion object {
        const val CODE = "INVALID_PAGE_REQUEST"
    }
}
