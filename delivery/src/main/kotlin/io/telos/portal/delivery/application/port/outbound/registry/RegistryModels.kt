package io.telos.portal.delivery.application.port.outbound.registry

import io.telos.portal.delivery.domain.model.ImageDigest
import java.time.Instant

data class RegistryImage(
    val digest: ImageDigest,
    val tags: List<String>,
    val pushedAt: Instant?,
    val size: Long,
    /** cosign 서명이 있다 */
    val signed: Boolean,
    /** SBOM attestation 이 있다 */
    val sbom: Boolean,
    /** 스캔이 없으면 null */
    val vulnerabilities: VulnerabilitySummary?,
)

data class VulnerabilitySummary(
    val status: String,
    val critical: Int,
    val high: Int,
    val medium: Int,
    val low: Int,
    val total: Int,
)

/** 이미지 한 쪽. 부속 아티팩트를 빼므로 items 가 pageSize 보다 적을 수 있다 */
data class RegistryImagePage(
    val items: List<RegistryImage>,
    val hasNext: Boolean,
)
