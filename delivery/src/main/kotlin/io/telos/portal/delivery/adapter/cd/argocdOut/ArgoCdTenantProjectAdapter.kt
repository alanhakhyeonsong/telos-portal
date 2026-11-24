package io.telos.portal.delivery.adapter.cd.argocdOut

import io.telos.portal.common.argocd.ArgoProject
import io.telos.portal.delivery.DeliveryPollEnabled
import io.telos.portal.delivery.adapter.common.config.DeliveryToolClients
import io.telos.portal.delivery.application.port.outbound.cd.TenantProject
import io.telos.portal.delivery.application.port.outbound.cd.TenantProjectOutPort
import io.telos.portal.delivery.domain.exception.InvalidIdentifierException
import io.telos.portal.delivery.domain.model.EnvironmentId
import io.telos.portal.delivery.domain.model.GitRepository
import io.telos.portal.delivery.domain.model.TenantId
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component

/**
 * 테넌트 프로젝트 tenant-<id> (telos-tenant 차트 AppProject, 2026-11-24 실측):
 * sourceRepos 는 테넌트 GitOps 저장소(GitHub SSH 주소)와 차트 레지스트리, destinations 는 대상 클러스터 이름과 app-<id>-* 네임스페이스
 */
@Component
@DeliveryPollEnabled
class ArgoCdTenantProjectAdapter(
    private val tools: DeliveryToolClients,
) : TenantProjectOutPort {
    override fun project(tenant: TenantId): TenantProject? = tools.argoCd.project("$PREFIX$tenant")?.let(::toTenantProject)

    override fun projects(): Map<TenantId, TenantProject> =
        tools.argoCd
            .projects()
            .filter { it.name.startsWith(PREFIX) }
            .mapNotNull { p ->
                val tenant =
                    try {
                        TenantId(p.name.removePrefix(PREFIX))
                    } catch (e: InvalidIdentifierException) {
                        log.warn("테넌트 프로젝트 이름 형식 오류로 건너뜀 project={} message={}", p.name, e.message)
                        return@mapNotNull null
                    }
                toTenantProject(p)?.let { tenant to it }
            }.sortedBy { it.first.value }
            .toMap()

    private fun toTenantProject(p: ArgoProject): TenantProject? {
        val repos =
            p.sourceRepos.mapNotNull { url ->
                GITHUB_URL.matchEntire(url)?.let { GitRepository(it.groupValues[1], it.groupValues[2]) }
            }
        if (repos.size != 1) {
            log.warn("테넌트 프로젝트의 GitHub 저장소가 하나가 아님 project={} count={}", p.name, repos.size)
            return null
        }
        val environments =
            p.destinationNames.distinct().mapNotNull {
                try {
                    EnvironmentId(it)
                } catch (e: InvalidIdentifierException) {
                    log.warn("테넌트 프로젝트 대상 이름 형식 오류로 건너뜀 project={} message={}", p.name, e.message)
                    null
                }
            }
        return TenantProject(repos.single(), environments)
    }

    private companion object {
        val log = LoggerFactory.getLogger(ArgoCdTenantProjectAdapter::class.java)
        const val PREFIX = "tenant-"
        val GITHUB_URL = Regex("^(?:git@github\\.com:|https://github\\.com/)([A-Za-z0-9._-]+)/([A-Za-z0-9._-]+?)(?:\\.git)?$")
    }
}
