package io.telos.portal.provisioner.application.port.outbound.catalog

import io.telos.portal.provisioner.domain.model.AppName
import io.telos.portal.provisioner.domain.model.AppSpec
import io.telos.portal.provisioner.domain.model.TenantId
import io.telos.portal.provisioner.domain.model.TenantSpec

/** 원하는 상태의 원본 (Git, design.md §3.14.1). 포털 DB 는 두지 않는다. */
interface TenantCatalogOutPort {
    /** tenants 디렉토리의 테넌트 파일 전체. 파일 이름과 id 가 다르면 InvalidIdentifierException */
    fun listTenants(): List<TenantSpec>

    /** tenants/<id>.yaml. 없으면 null */
    fun findTenant(id: TenantId): TenantSpec?

    /** 테넌트 GitOps 저장소의 앱. 저장소가 없으면 빈 목록 */
    fun listApps(tenant: TenantSpec): List<AppSpec>

    /** 테넌트 GitOps 저장소의 apps/<app>/app.yaml. 없으면 null */
    fun findApp(
        tenant: TenantSpec,
        app: AppName,
    ): AppSpec?
}
