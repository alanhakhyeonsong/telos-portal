package io.telos.portal.delivery.application.service

import io.telos.portal.common.http.ToolApiException
import io.telos.portal.delivery.DeliveryPollEnabled
import io.telos.portal.delivery.application.port.inbound.platform.ListTenantsInPort
import io.telos.portal.delivery.application.port.inbound.platform.TenantList
import io.telos.portal.delivery.application.port.inbound.platform.TenantOverview
import io.telos.portal.delivery.application.port.inbound.platform.TenantRowState
import io.telos.portal.delivery.application.port.outbound.catalog.CatalogTenant
import io.telos.portal.delivery.application.port.outbound.catalog.PlatformCatalogOutPort
import io.telos.portal.delivery.application.port.outbound.cd.BuildAreaOutPort
import io.telos.portal.delivery.application.port.outbound.cd.BuildAreaState
import io.telos.portal.delivery.application.port.outbound.cd.SyncStateOutPort
import io.telos.portal.delivery.application.port.outbound.cd.TenantProjectOutPort
import io.telos.portal.delivery.application.service.support.TenantRegistrationFiles
import io.telos.portal.delivery.application.service.support.ToolFailures
import io.telos.portal.delivery.domain.exception.InvalidIdentifierException
import io.telos.portal.delivery.domain.exception.ToolApiFailedException
import io.telos.portal.delivery.domain.model.TenantId
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service

/**
 * 운영 > 테넌트 목록 (5-5 P5g, 계획 portal-tenant-registration TR-D7). 테넌트 프로젝트와 테넌트 앱을 한 번씩 읽고,
 * 카탈로그 main 의 테넌트 파일과 열린 등록 PR 을 합친다. 카탈로그를 못 읽으면 예전처럼 프로젝트 행만 준다(목록은 실패시키지 않는다).
 * 행 상태 READY 는 빌드 영역 build-<id> Healthy 이고 (저장소를 쓰면) 프로젝트가 있는 것이다(드라이런은 하지 않는다)
 */
@Service
@DeliveryPollEnabled
class ListTenantsUseCase(
    private val projects: TenantProjectOutPort,
    private val syncStates: SyncStateOutPort,
    private val catalog: PlatformCatalogOutPort,
    private val buildAreas: BuildAreaOutPort,
) : ListTenantsInPort {
    override fun tenants(): TenantList {
        val all = tool { projects.projects() }
        val appsByTenant =
            tool { syncStates.applications() }
                .groupBy({ it.scope.tenant }, { it.scope.app })
                .mapValues { (_, apps) -> apps.distinct().size }
        val view = catalogView()
        val files = view?.files.orEmpty()
        val registering = view?.registering.orEmpty().filterKeys { it !in files }
        val ids = (all.keys + files.keys + registering.keys).sortedBy { it.value }
        val rows =
            ids.map { tenant ->
                val project = all[tenant]
                val pr = registering[tenant]
                if (pr != null && project == null) {
                    return@map TenantOverview(tenant, null, emptyList(), appsByTenant[tenant] ?: 0, TenantRowState.REGISTERING, pr)
                }
                val file = files[tenant]
                val usesRepository = file?.gitopsRepository != null || file == null
                // 팀마다 한 번 조회한다. 테넌트 수가 적고(수십 이하) Argo CD 에 라벨로 묶어 읽을 수 있는 선택자가 없다
                val built = tool { buildAreas.buildArea(tenant) } == BuildAreaState.READY
                val state = if (built && (!usesRepository || project != null)) TenantRowState.READY else TenantRowState.PREPARING
                TenantOverview(
                    tenant,
                    project?.gitopsRepository ?: file?.gitopsRepository,
                    project?.environments.orEmpty(),
                    appsByTenant[tenant] ?: 0,
                    state,
                    null,
                )
            }
        return TenantList(rows, view != null)
    }

    /** 카탈로그 main 테넌트 파일과 열린 등록 PR. 포털 App 이 없거나 GitHub 호출이 실패하면 null */
    private fun catalogView(): CatalogView? =
        try {
            if (!catalog.accessible()) {
                log.info("카탈로그 저장소에 포털 App 이 없어 테넌트 목록을 프로젝트로만 만든다")
                null
            } else {
                // 테넌트 파일을 하나씩 읽는다(contents API 에 여러 파일 읽기가 없다). 테넌트 수가 적다
                val files = catalog.tenantIds().mapNotNull { id -> catalog.tenant(id, null)?.let { id to it } }.toMap()
                val registering =
                    catalog
                        .openProposals(TenantRegistrationFiles.BRANCH_PREFIX)
                        .mapNotNull { p -> TenantRegistrationFiles.tenantOf(p.branch)?.let(::tenantOrNull)?.let { it to p.url } }
                        .toMap()
                CatalogView(files, registering)
            }
        } catch (e: ToolApiException) {
            log.warn("카탈로그 읽기 실패로 테넌트 목록을 프로젝트로만 만든다 summary={}", ToolFailures.summary(e))
            null
        }

    /** 등록 브랜치 이름의 팀 ID. 형식이 틀리면(사람이 만든 브랜치) 목록에서 뺀다 */
    private fun tenantOrNull(id: String): TenantId? =
        try {
            TenantId(id)
        } catch (e: InvalidIdentifierException) {
            log.warn("등록 브랜치의 팀 ID 형식 오류로 건너뜀 message={}", e.message)
            null
        }

    private fun <T> tool(call: () -> T): T =
        try {
            call()
        } catch (e: ToolApiException) {
            throw ToolApiFailedException(ROLE, e.status)
        }

    private class CatalogView(
        val files: Map<TenantId, CatalogTenant>,
        /** 팀 ID → 열린 등록 PR 주소 */
        val registering: Map<TenantId, String>,
    )

    private companion object {
        val log = LoggerFactory.getLogger(ListTenantsUseCase::class.java)
        const val ROLE = "gitops-cd"
    }
}
