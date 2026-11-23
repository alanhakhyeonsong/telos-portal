package io.telos.portal.provisioner.application.port.outbound.catalog

import io.telos.portal.provisioner.domain.model.AppName
import io.telos.portal.provisioner.domain.model.AppSpec
import io.telos.portal.provisioner.domain.model.TenantId
import io.telos.portal.provisioner.domain.model.TenantSpec

/** 원하는 상태의 원본 (Git, design.md §3.14.1). 포털 DB 는 두지 않는다. */
interface TenantCatalogOutPort {
    fun listTenants(): List<TenantSpec>

    fun findTenant(id: TenantId): TenantSpec?

    /** 테넌트 GitOps 저장소의 앱. 저장소가 없으면 빈 목록 */
    fun listApps(tenant: TenantSpec): List<AppSpec>

    fun findApp(
        tenant: TenantSpec,
        app: AppName,
    ): AppSpec?
}
