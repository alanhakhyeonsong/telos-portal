package io.telos.portal.delivery.application.service

import io.telos.portal.common.http.ToolApiException
import io.telos.portal.delivery.DeliveryPollEnabled
import io.telos.portal.delivery.application.port.inbound.platform.RegistrationStatus
import io.telos.portal.delivery.application.port.inbound.platform.TenantRegistrationStatusInPort
import io.telos.portal.delivery.application.port.outbound.catalog.PlatformCatalogOutPort
import io.telos.portal.delivery.application.port.outbound.cd.BuildAreaOutPort
import io.telos.portal.delivery.application.port.outbound.cd.TenantProjectOutPort
import io.telos.portal.delivery.application.port.outbound.reconcile.TenantReconcilePreviewOutPort
import io.telos.portal.delivery.application.port.outbound.scm.RepositoryAccessOutPort
import io.telos.portal.delivery.application.service.support.RegistrationJudge
import io.telos.portal.delivery.application.service.support.TenantRegistrationFiles
import io.telos.portal.delivery.application.service.support.ToolFailures
import io.telos.portal.delivery.domain.exception.CatalogWriteUnavailableException
import io.telos.portal.delivery.domain.exception.ScmApiFailedException
import io.telos.portal.delivery.domain.exception.TenantNotFoundException
import io.telos.portal.delivery.domain.exception.ToolApiFailedException
import io.telos.portal.delivery.domain.model.TenantId
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap

/**
 * 팀 등록 상태 (계획 portal-tenant-registration "등록 상태 판정", TR-D2). 상태를 저장하지 않고 원본을 그때 읽는다:
 * 카탈로그 PR·파일(GitHub) → 빌드 영역(Argo CD build-<id>) → 배포 프로젝트(AppProject tenant-<id>) → GitOps 저장소(포털 App 설치)
 * → 대조 드라이런(프로비저너 포트) → 첫 team-admin(안내만, TR-D4 보류).
 * 앞 단계가 DONE·NOT_APPLICABLE 이 아니면 뒤 단계 원본은 읽지 않는다(GitHub 레이트 리밋, 클러스터 호출 줄이기).
 * 판정은 RegistrationJudge 가 하고, 이 클래스는 읽을지 말지와 순서만 정한다. 결과는 테넌트별로 30초 둔다
 */
@Service
@DeliveryPollEnabled
class TenantRegistrationStatusUseCase(
    private val catalog: PlatformCatalogOutPort,
    private val buildAreas: BuildAreaOutPort,
    private val projects: TenantProjectOutPort,
    private val repositories: RepositoryAccessOutPort,
    private val reconcile: TenantReconcilePreviewOutPort,
    private val judge: RegistrationJudge,
    private val clock: Clock = Clock.systemUTC(),
) : TenantRegistrationStatusInPort {
    private val cache = ConcurrentHashMap<TenantId, Cached>()

    override fun status(tenant: TenantId): RegistrationStatus {
        val now = clock.instant()
        cache[tenant]?.takeIf { it.until.isAfter(now) }?.let { return it.status }
        val status = evaluate(tenant)
        if (cache.size >= MAX_CACHE) cache.clear()
        cache[tenant] = Cached(status, now.plus(TTL))
        return status
    }

    private fun evaluate(tenant: TenantId): RegistrationStatus {
        if (!scm { catalog.accessible() }) throw CatalogWriteUnavailableException()
        val branch = TenantRegistrationFiles.branch(tenant)
        val proposal = scm { catalog.latestProposal(branch) }
        val merged = scm { catalog.tenant(tenant, null) }
        if (merged == null && proposal == null) throw TenantNotFoundException()
        // 병합 전에는 PR 브랜치의 파일로 저장소 사용 여부와 team-admin 을 안다. 닫힌 PR 은 브랜치가 지워졌을 수 있어 읽지 않는다
        val source = if (merged != null) null else branch.takeIf { proposal?.open == true }
        val spec = merged ?: source?.let { scm { catalog.tenant(tenant, it) } }
        val admins = if (merged != null || source != null) scm { catalog.teamAdmins(tenant, source) } else emptyList()

        val steps = judge.begin(tenant)
        steps.catalogPr(proposal, merged != null)
        steps.buildArea { tool { buildAreas.buildArea(tenant) } }
        steps.deployProject(spec) { tool { projects.project(tenant) } != null }
        steps.gitopsRepository(spec) { repo -> scm { repositories.portalAppInstalled(repo) } }
        steps.reconcile(reconcile.available()) { reconcile.preview(tenant) }
        steps.teamAdmins(admins)
        return steps.result(proposal)
    }

    private fun <T> scm(call: () -> T): T =
        try {
            call()
        } catch (e: ToolApiException) {
            log.warn("등록 상태 GitHub 호출 실패 summary={}", ToolFailures.summary(e))
            throw ScmApiFailedException(e.status)
        }

    private fun <T> tool(call: () -> T): T =
        try {
            call()
        } catch (e: ToolApiException) {
            log.warn("등록 상태 Argo CD 호출 실패 summary={}", ToolFailures.summary(e))
            throw ToolApiFailedException(GITOPS_CD, e.status)
        }

    private class Cached(
        val status: RegistrationStatus,
        val until: Instant,
    )

    private companion object {
        val log = LoggerFactory.getLogger(TenantRegistrationStatusUseCase::class.java)
        val TTL: Duration = Duration.ofSeconds(30)
        const val MAX_CACHE = 200
        const val GITOPS_CD = "gitops-cd"
    }
}
