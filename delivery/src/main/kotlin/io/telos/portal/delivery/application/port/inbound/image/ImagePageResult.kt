package io.telos.portal.delivery.application.port.inbound.image

import io.telos.portal.delivery.application.port.outbound.registry.RegistryImage

/** 이미지 한 쪽. nextPage 가 null 이면 마지막 쪽이다 */
data class ImagePageResult(
    val items: List<RegistryImage>,
    val nextPage: Int?,
)
