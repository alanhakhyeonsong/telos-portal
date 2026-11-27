package io.telos.portal.delivery.application

import io.telos.portal.common.http.ToolApiException
import io.telos.portal.delivery.application.port.outbound.catalog.CatalogProposal
import io.telos.portal.delivery.application.port.outbound.catalog.CatalogTenant
import io.telos.portal.delivery.application.port.outbound.catalog.PlatformCatalogOutPort
import io.telos.portal.delivery.application.service.support.TenantRegistrationSettings
import io.telos.portal.delivery.domain.model.BuildQuota
import io.telos.portal.delivery.domain.model.EnvironmentId
import io.telos.portal.delivery.domain.model.GitRepository
import io.telos.portal.delivery.domain.model.QuotaPreset
import io.telos.portal.delivery.domain.model.TenantId

/** 팀 등록 시험의 설정과 카탈로그 가짜 (TenantId 가 검증 생성자를 가진 value class 라 MockK 대신 가짜 구현, CLAUDE.md §7) */
object CatalogFakes {
    val settings =
        TenantRegistrationSettings(
            catalogRepository = GitRepository("alanhakhyeonsong", "telos-gitops"),
            portalAppSlug = "telos-portal-nhncloud",
            provisionerAppSlug = "telos-provisioner-nhncloud",
            quotaPresets =
                listOf(
                    QuotaPreset("small", BuildQuota("2", "2", "3Gi", "5Gi")),
                    QuotaPreset("medium", BuildQuota("4", "4", "6Gi", "10Gi")),
                ),
            targetClusters = listOf(EnvironmentId("alpha-kr1")),
        )

    fun pr(
        tenant: String,
        number: Long,
        open: Boolean = true,
        merged: Boolean = false,
    ) = CatalogProposal(
        number,
        "https://github.com/alanhakhyeonsong/telos-gitops/pull/$number",
        "portal/register-tenant-$tenant",
        open,
        merged,
    )

    class FakeCatalog : PlatformCatalogOutPort {
        var installed = true
        var failure: Int? = null
        var proposeFailure: Int? = null

        /** main 의 테넌트 파일 */
        val files = mutableMapOf<String, CatalogTenant>()

        /** 브랜치 → 테넌트 파일 */
        val branchFiles = mutableMapOf<String, CatalogTenant>()
        val bindingsOnly = mutableSetOf<String>()
        val admins = mutableMapOf<String?, List<String>>()
        val proposals = mutableListOf<CatalogProposal>()
        val deleted = mutableListOf<String>()
        val proposed = mutableListOf<Triple<String, Map<String, String>, Pair<String, String>>>()
        val calls = mutableListOf<String>()

        private fun call(name: String) {
            calls += name
            failure?.let { throw ToolApiException("GET", "/repos/x", it) }
        }

        override fun accessible(): Boolean {
            call("accessible")
            return installed
        }

        override fun tenantIds(): List<TenantId> {
            call("tenantIds")
            return files.keys.sorted().map(::TenantId)
        }

        override fun tenant(
            tenant: TenantId,
            branch: String?,
        ): CatalogTenant? {
            call("tenant:${branch ?: "main"}")
            return if (branch == null) files[tenant.value] else branchFiles[branch]
        }

        override fun registered(tenant: TenantId): Boolean {
            call("registered")
            return tenant.value in files || tenant.value in bindingsOnly
        }

        override fun teamAdmins(
            tenant: TenantId,
            branch: String?,
        ): List<String> {
            call("teamAdmins:${branch ?: "main"}")
            return admins[branch].orEmpty()
        }

        override fun openProposals(branchPrefix: String): List<CatalogProposal> {
            call("openProposals")
            return proposals.filter { it.open && it.branch.startsWith(branchPrefix) }
        }

        override fun latestProposal(branch: String): CatalogProposal? {
            call("latestProposal")
            return proposals.lastOrNull { it.branch == branch }
        }

        override fun deleteBranch(branch: String): Boolean {
            call("deleteBranch")
            deleted += branch
            return false
        }

        override fun propose(
            branch: String,
            files: Map<String, String>,
            title: String,
            body: String,
        ): CatalogProposal {
            call("propose")
            proposeFailure?.let { throw ToolApiException("POST", "/repos/x/pulls", it) }
            proposed += Triple(branch, files, title to body)
            return CatalogProposal(12, "https://github.com/alanhakhyeonsong/telos-gitops/pull/12", branch, open = true, merged = false)
        }
    }
}
