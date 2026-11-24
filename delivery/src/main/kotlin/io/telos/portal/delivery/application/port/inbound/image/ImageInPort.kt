package io.telos.portal.delivery.application.port.inbound.image

import io.telos.portal.delivery.application.port.inbound.app.AppKey

/** 앱 상세 > 이미지 (design.md §3.13.5): digest, 태그, 서명, SBOM, 취약점 요약. 인가는 부르는 쪽이 먼저 한다 */
interface ImageInPort {
    /**
     * push 시각 내림차순 한 쪽. 저장소가 아직 없으면(빌드 전) 빈 목록. 레지스트리 쪽 수는 한 쪽에 limit 개 이하다.
     * 도구 호출이 실패하면 ToolApiFailedException(502)
     */
    fun list(
        app: AppKey,
        limit: Int,
        page: Int,
    ): ImagePageResult
}
