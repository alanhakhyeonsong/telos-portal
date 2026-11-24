package io.telos.portal.delivery.adapter.image.restIn

import io.telos.portal.delivery.application.port.outbound.registry.RegistryImage
import java.time.Instant

/** 이미지 항목 (CLAUDE.md §5-1). 배포 기준은 digest 이고 태그는 사람이 읽는 값이다 (ADR 0013) */
data class ImageResponse(
    val digest: String,
    val tags: List<String>,
    val pushedAt: Instant?,
    val size: Long,
    val signed: Boolean,
    val sbom: Boolean,
    /** 스캔이 없으면 null */
    val vulnerabilities: VulnerabilitiesResponse?,
) {
    companion object {
        fun from(r: RegistryImage) =
            ImageResponse(
                digest = r.digest.value,
                tags = r.tags,
                pushedAt = r.pushedAt,
                size = r.size,
                signed = r.signed,
                sbom = r.sbom,
                vulnerabilities =
                    r.vulnerabilities?.let {
                        VulnerabilitiesResponse(
                            it.status,
                            it.critical,
                            it.high,
                            it.medium,
                            it.low,
                            it.total,
                        )
                    },
            )
    }
}

data class VulnerabilitiesResponse(
    /** 스캐너 상태 원문 (예: Success) */
    val status: String,
    val critical: Int,
    val high: Int,
    val medium: Int,
    val low: Int,
    val total: Int,
)
