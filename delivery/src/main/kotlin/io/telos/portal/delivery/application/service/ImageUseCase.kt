package io.telos.portal.delivery.application.service

import io.telos.portal.common.http.ToolApiException
import io.telos.portal.delivery.DeliveryPollEnabled
import io.telos.portal.delivery.application.port.inbound.app.AppKey
import io.telos.portal.delivery.application.port.inbound.image.ImageInPort
import io.telos.portal.delivery.application.port.inbound.image.ImagePageResult
import io.telos.portal.delivery.application.port.outbound.registry.ImageRegistryOutPort
import io.telos.portal.delivery.application.service.support.ToolFailures
import io.telos.portal.delivery.domain.exception.ToolApiFailedException
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service

/** 이미지 조회 (읽기 전용 robot, design.md §3.11.4). 레지스트리 쪽 번호로 이어 읽는다 */
@Service
@DeliveryPollEnabled
class ImageUseCase(
    private val registry: ImageRegistryOutPort,
) : ImageInPort {
    override fun list(
        app: AppKey,
        limit: Int,
        page: Int,
    ): ImagePageResult {
        val result =
            try {
                registry.images(app.tenant, app.app, page, limit)
            } catch (e: ToolApiException) {
                log.warn("레지스트리 호출 실패 summary={}", ToolFailures.summary(e))
                throw ToolApiFailedException(ROLE, e.status)
            } ?: return ImagePageResult(emptyList(), null)
        return ImagePageResult(result.items, if (result.hasNext) page + 1 else null)
    }

    private companion object {
        val log = LoggerFactory.getLogger(ImageUseCase::class.java)
        const val ROLE = "container-registry"
    }
}
