package io.telos.portal.delivery.application.port.outbound.catalog

import io.telos.portal.delivery.domain.model.GitRepository
import io.telos.portal.delivery.domain.model.TenantId

/** 테넌트 파일(tenants/<id>.yaml)에서 포털이 쓰는 값. targetClusters 는 파일에 없으면 null(프로필의 대상 전부) */
data class CatalogTenant(
    val tenant: TenantId,
    val gitopsRepository: GitRepository?,
    val targetClusters: List<String>?,
)

/** 카탈로그 저장소 PR. branch 는 PR 브랜치 이름이다 */
data class CatalogProposal(
    val number: Long,
    val url: String,
    val branch: String,
    val open: Boolean,
    val merged: Boolean,
)
