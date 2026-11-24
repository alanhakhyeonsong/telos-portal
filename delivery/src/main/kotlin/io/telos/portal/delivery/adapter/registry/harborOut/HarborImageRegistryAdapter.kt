package io.telos.portal.delivery.adapter.registry.harborOut

import io.telos.portal.common.harbor.HarborArtifact
import io.telos.portal.delivery.DeliveryPollEnabled
import io.telos.portal.delivery.adapter.common.config.DeliveryToolClients
import io.telos.portal.delivery.application.port.outbound.registry.ImageRegistryOutPort
import io.telos.portal.delivery.application.port.outbound.registry.RegistryImage
import io.telos.portal.delivery.application.port.outbound.registry.RegistryImagePage
import io.telos.portal.delivery.application.port.outbound.registry.VulnerabilitySummary
import io.telos.portal.delivery.domain.exception.InvalidIdentifierException
import io.telos.portal.delivery.domain.model.AppName
import io.telos.portal.delivery.domain.model.ImageDigest
import io.telos.portal.delivery.domain.model.TenantId
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component
import java.time.Instant
import java.time.format.DateTimeParseException

/**
 * Harbor 아티팩트 → 이미지 (2026-11-24 실측, 포털 조회 robot). 프로젝트 = 테넌트, 저장소 = 앱 (design.md §3.7).
 * - SBOM attestation(태그 sha256-<hex>.att)은 목록에서 빼고, 같은 쪽에 그 이미지의 attestation 이 있으면 sbom=true, 없으면 태그로 한 번 더 찾는다
 * - 서명은 accessory signature.cosign 이다
 */
@Component
@DeliveryPollEnabled
class HarborImageRegistryAdapter(
    private val tools: DeliveryToolClients,
) : ImageRegistryOutPort {
    override fun images(
        tenant: TenantId,
        app: AppName,
        page: Int,
        pageSize: Int,
    ): RegistryImagePage? {
        val raw = tools.harbor.artifacts(tenant.value, app.value, page, pageSize) ?: return null
        val attested =
            raw.items
                .flatMap { it.tags }
                .filter { it.endsWith(ATTESTATION) }
                .toSet()
        val images =
            raw.items.filterNot { a -> a.tags.isNotEmpty() && a.tags.all { it.endsWith(ATTESTATION) } }.mapNotNull { a ->
                try {
                    val tag = a.digest.replace(":", "-") + ATTESTATION
                    // 같은 쪽에 없으면 다른 쪽에 있을 수 있어 태그로 찾는다(이미지마다 한 번, 쪽 크기만큼)
                    val sbom = tag in attested || tools.harbor.artifactExists(tenant.value, app.value, tag)
                    toImage(a, sbom)
                } catch (e: InvalidIdentifierException) {
                    log.warn("아티팩트 값 형식 오류로 건너뜀 project={} message={}", tenant, e.message)
                    null
                }
            }
        return RegistryImagePage(images, raw.hasNext)
    }

    private fun toImage(
        a: HarborArtifact,
        sbom: Boolean,
    ) = RegistryImage(
        digest = ImageDigest(a.digest),
        tags = a.tags,
        pushedAt =
            try {
                Instant.parse(a.pushTime)
            } catch (_: DateTimeParseException) {
                null
            },
        size = a.size,
        signed = SIGNATURE in a.accessoryTypes,
        sbom = sbom,
        vulnerabilities = a.vulnerabilities?.let { VulnerabilitySummary(it.status, it.critical, it.high, it.medium, it.low, it.total) },
    )

    private companion object {
        val log = LoggerFactory.getLogger(HarborImageRegistryAdapter::class.java)
        const val ATTESTATION = ".att"
        const val SIGNATURE = "signature.cosign"
    }
}
