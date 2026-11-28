package io.telos.portal.delivery.application.service

import io.telos.portal.delivery.DeliveryPollEnabled
import io.telos.portal.delivery.application.port.inbound.refresh.DeliveryEvent
import io.telos.portal.delivery.application.port.inbound.refresh.RefreshDeliveryInPort
import io.telos.portal.delivery.application.port.inbound.refresh.RefreshOutcome
import io.telos.portal.delivery.application.port.outbound.cd.AppSyncState
import io.telos.portal.delivery.application.port.outbound.cd.SyncStateOutPort
import io.telos.portal.delivery.application.service.support.DeliveryReconciler
import io.telos.portal.delivery.application.service.support.DeployEnvPolicy
import io.telos.portal.delivery.application.service.support.PollSettings
import io.telos.portal.delivery.application.service.support.ToolCalls
import io.telos.portal.delivery.domain.exception.InvalidIdentifierException
import io.telos.portal.delivery.domain.model.AppName
import io.telos.portal.delivery.domain.model.DeliveryScope
import io.telos.portal.delivery.domain.model.TenantId
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import java.util.concurrent.ConcurrentHashMap

/**
 * 이벤트 → 앱 하나 즉시 조회 (5-5 P4). 대상은 이벤트 본문이 아니라 Job 경로·Application 이름에서 다시 계산하고 GitOps 도구에서 확인한다.
 * 같은 대상의 조회가 진행 중이면 겹쳐 부르지 않는다(동기화 한 번에 Argo CD 가 이벤트를 여러 개 보낸다). 놓친 변화는 주기 조회가 맞춘다
 */
@Service
@DeliveryPollEnabled
class RefreshDeliveryUseCase(
    private val syncStates: SyncStateOutPort,
    private val reconciler: DeliveryReconciler,
    private val settings: PollSettings,
    private val deployEnvPolicy: DeployEnvPolicy,
) : RefreshDeliveryInPort {
    private val running = ConcurrentHashMap.newKeySet<DeliveryScope>()

    override fun refresh(event: DeliveryEvent): RefreshOutcome {
        val target =
            when (event) {
                is DeliveryEvent.CiJob -> ciTarget(event.jobPath)
                is DeliveryEvent.GitOpsApplication ->
                    ToolCalls.call(
                        ToolCalls.GITOPS_CD,
                    ) { syncStates.application(event.name.also(::requireName)) }
            } ?: return RefreshOutcome.IGNORED
        return reconcile(target)
    }

    private fun reconcile(target: AppSyncState): RefreshOutcome {
        if (!running.add(target.scope)) return RefreshOutcome.COALESCED
        try {
            val changed = reconciler.reconcile(target)
            log.debug("배포 기록 이벤트 조회 scope={} changed={}", target.scope, changed)
            return RefreshOutcome.REFRESHED
        } finally {
            running.remove(target.scope)
        }
    }

    /** <tenant>/<app>/<branch>. 배포 브랜치가 아니면 대상이 아니다(null). 환경은 그 테넌트의 CI 자동 배포 환경이다(DeployEnvPolicy) */
    private fun ciTarget(jobPath: String): AppSyncState? {
        val parts = jobPath.split('/')
        if (jobPath.length > MAX_INPUT ||
            parts.size != JOB_PARTS
        ) {
            throw InvalidIdentifierException("Job 경로 형식이 아닙니다 (길이 ${jobPath.length})")
        }
        if (parts[2] != settings.ciBranch) return null
        val tenant = TenantId(parts[0])
        val app = AppName(parts[1])
        return ToolCalls.call(ToolCalls.GITOPS_CD) { syncStates.applications(tenant, app) }.let(deployEnvPolicy::pick)
    }

    private fun requireName(name: String) {
        if (!APPLICATION_NAME.matches(name)) throw InvalidIdentifierException("Application 이름 형식이 아닙니다 (길이 ${name.length})")
    }

    private companion object {
        val log = LoggerFactory.getLogger(RefreshDeliveryUseCase::class.java)
        const val JOB_PARTS = 3
        const val MAX_INPUT = 300

        /** Kubernetes 오브젝트 이름 (RFC 1123 subdomain, 253자) */
        val APPLICATION_NAME = Regex("^[a-z0-9]([-a-z0-9.]{0,251}[a-z0-9])?$")
    }
}
