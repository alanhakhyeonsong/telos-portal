package io.telos.portal.delivery.application.service

import io.telos.portal.common.http.ToolApiException
import io.telos.portal.delivery.DeliveryPollEnabled
import io.telos.portal.delivery.application.port.inbound.strategy.ChangeDeliveryStrategyInPort
import io.telos.portal.delivery.application.port.inbound.strategy.ChangeStrategyCommand
import io.telos.portal.delivery.application.port.inbound.strategy.StrategyChangeMode
import io.telos.portal.delivery.application.port.inbound.strategy.StrategyChangeResult
import io.telos.portal.delivery.application.port.outbound.cd.AppRefreshOutPort
import io.telos.portal.delivery.application.port.outbound.cd.SyncStateOutPort
import io.telos.portal.delivery.application.port.outbound.quota.QuotaOutPort
import io.telos.portal.delivery.application.port.outbound.rollout.ObservedRollout
import io.telos.portal.delivery.application.port.outbound.rollout.RolloutStateOutPort
import io.telos.portal.delivery.application.port.outbound.scm.AppDefinitionOutPort
import io.telos.portal.delivery.application.port.outbound.workload.RolloutReplicaSetsOutPort
import io.telos.portal.delivery.application.service.support.CommitText
import io.telos.portal.delivery.application.service.support.DeployEnvPolicy
import io.telos.portal.delivery.application.service.support.PollSettings
import io.telos.portal.delivery.application.service.support.StrategyFiles
import io.telos.portal.delivery.application.service.support.ToolCalls
import io.telos.portal.delivery.application.service.support.ToolCalls.GITOPS_CD
import io.telos.portal.delivery.application.service.support.ToolCalls.RUNTIME
import io.telos.portal.delivery.application.service.support.ToolCalls.SOURCE_CONTROL
import io.telos.portal.delivery.application.service.support.ToolFailures
import io.telos.portal.delivery.domain.exception.AppNotFoundException
import io.telos.portal.delivery.domain.exception.ChartVersionUnsupportedException
import io.telos.portal.delivery.domain.exception.RolloutInProgressException
import io.telos.portal.delivery.domain.exception.RolloutScaleDownPendingException
import io.telos.portal.delivery.domain.exception.StrategyNotSupportedException
import io.telos.portal.delivery.domain.model.AppName
import io.telos.portal.delivery.domain.model.BlueGreenQuota
import io.telos.portal.delivery.domain.model.ChartVersion
import io.telos.portal.delivery.domain.model.DeliveryScope
import io.telos.portal.delivery.domain.model.DeliveryStrategy
import io.telos.portal.delivery.domain.model.EnvironmentId
import io.telos.portal.delivery.domain.model.QuotaWarning
import io.telos.portal.delivery.domain.model.TenantId
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import java.time.Clock

/**
 * 배포 전략 변경 (계획서 핵심 로직 1, PD-D3·D4, ADR 0035). apps/<app>/values-strategy.yaml 을 통째로 쓴다. 파일은 앱 공통이라 모든 환경에 걸린다.
 * - 블루그린·카나리는 workload.type service 만(values.yaml, 없으면 차트 기본 service)
 * - 블루그린·카나리와 점진 → 롤링 1단계(detach)는 app.yaml chart.version 이 0.5.0 이상이어야 한다(아니면 422 CHART_VERSION_UNSUPPORTED)
 * - 어느 환경이든 Rollout 이 진행 중(Paused·Progressing)이면 거부한다(진행 중 전략을 바꾸면 Rollout 이 지워지거나 다시 만들어진다)
 * - 점진 → 롤링 1단계(detach)는 Service selector 에서 해시 라벨을 빼므로, Rollout 이 소유한 ReplicaSet 중 안정 버전이 아닌 것이 남아 있으면(정리 지연 중)
 *   거부한다(409 ROLLOUT_SCALE_DOWN_PENDING, 2026-12-06 nhncloud 실측). ReplicaSet 조회 포트는 런타임 조회가 켜진 실행에만 있고 없으면 경고만 준다.
 *   한계: 이 검사는 요청 시점 최선 노력 사전검사다. PR 모드(사람이 병합)에서는 병합 시점 상태를 보장하지 않고, 검사와 동기화 사이에 새 배포가 시작된 뒤 중단되는 경합도 막지 못한다
 * - 롤링 → 점진, 점진 사이는 한 번에 쓴다. 점진 → 롤링은 1단계(detach)만 쓰고 2단계는 주기 조회가 이어 간다(ContinueStrategySwitchUseCase)
 * - 모든 환경이 CI 자동 배포 환경이면 기본 브랜치에 커밋, 아니면 PR(롤백과 같은 판정 DeployEnvPolicy)
 * - 커밋했으면 환경마다 Application 을 hard refresh 한다(최선 노력, 실패는 경고 로그만). 오래된 매니페스트 캐시로
 *   HTTPRoute 를 건너뛴 동기화가 Rollout 을 멈춘 일을 막는다(2026-11-30 실측). PR 은 병합 전이라 부르지 않는다
 * - 블루그린으로 바꿀 때 환경마다 앱 네임스페이스 쿼터 여유를 보고 부족하거나 확인하지 못하면 경고만 준다(PD-D7, 차단하지 않는다).
 *   쿼터 조회 포트는 런타임 조회가 켜진 실행에만 있다(없으면 "확인 못함")
 */
@Service
@DeliveryPollEnabled
class ChangeDeliveryStrategyUseCase(
    private val syncStates: SyncStateOutPort,
    private val rollouts: RolloutStateOutPort,
    private val definitions: AppDefinitionOutPort,
    private val refresher: AppRefreshOutPort,
    private val deployEnvPolicy: DeployEnvPolicy,
    private val settings: PollSettings,
    private val quotas: QuotaOutPort?,
    private val replicaSets: RolloutReplicaSetsOutPort?,
    private val clock: Clock = Clock.systemUTC(),
) : ChangeDeliveryStrategyInPort {
    override fun configureEnvironment(
        tenant: TenantId,
        app: AppName,
    ): EnvironmentId =
        deployEnvPolicy.pick(ToolCalls.call(GITOPS_CD) { syncStates.applications(tenant, app) })?.scope?.environment
            ?: settings.ciEnvironment

    override fun change(command: ChangeStrategyCommand): StrategyChangeResult {
        val states = ToolCalls.call(GITOPS_CD) { syncStates.applications(command.tenant, command.app) }
        if (states.isEmpty()) throw AppNotFoundException()
        val repository = states.first().repository
        if (command.strategy.progressive) {
            val type = ToolCalls.call(SOURCE_CONTROL) { definitions.workloadType(repository, command.app) } ?: SERVICE
            if (type != SERVICE) throw StrategyNotSupportedException()
        }
        // 환경마다 한 번씩 조회한다(환경 수는 프로필의 대상 클러스터 수뿐이다)
        val observed = states.mapNotNull { s -> ToolCalls.call(GITOPS_CD) { rollouts.rollout(s.scope) }?.let { s.scope to it } }
        val views = observed.map { it.second.view }
        if (views.any { it.inProgress }) throw RolloutInProgressException()
        val attached = views.firstOrNull { it.strategy.progressive && !it.detached }?.strategy
        val detachFrom = attached?.takeIf { command.strategy == DeliveryStrategy.ROLLING }
        val twoStep = detachFrom != null
        val desired =
            detachFrom?.let { StrategyFiles.detach(it, clock.instant()) }
                ?: StrategyFiles.direct(command.strategy, command.preset, command.manualGate)
        // Rollout·detach 를 쓰는 값은 차트 0.5.0 부터다. RollingUpdate 로 바로 쓰는 요청은 검사하지 않는다(그 전 버전도 아는 값)
        if (desired.strategy != DeliveryStrategy.ROLLING.chartValue) {
            val version = ToolCalls.call(SOURCE_CONTROL) { definitions.chartVersion(repository, command.app) }
            if (!ChartVersion.supportsProgressive(version)) throw ChartVersionUnsupportedException(version)
        }
        val current = ToolCalls.call(SOURCE_CONTROL) { definitions.strategyFile(repository, command.app, BASE) }
        if (StrategyFiles.same(current, desired)) {
            log.info(
                "배포 전략 변경 없음 tenant={} app={} strategy={} requestId={}",
                command.tenant,
                command.app,
                command.strategy,
                command.requestId,
            )
            return StrategyChangeResult(command.strategy, twoStep, StrategyChangeMode.UNCHANGED, null, null)
        }
        val warnings =
            when {
                command.strategy == DeliveryStrategy.BLUE_GREEN -> states.flatMap { quotaWarnings(it.scope) }
                twoStep -> observed.mapNotNull { (scope, o) -> requireScaledDown(scope, o) }
                else -> emptyList()
            }
        val content = StrategyFiles.render(desired)
        val who = CommitText.safeName(command.requestedBy)
        val step = if (twoStep) " (1/2 detach)" else ""
        val title = "strategy(${command.app}): ${desired.strategy}$step"
        val body = "요청 ${command.requestId}, 사용자 $who. 배포 전략을 ${command.strategy.name} 로 바꾼다 (Telos 포털, ADR 0035)"
        val result =
            if (states.all(deployEnvPolicy::deployEnv)) {
                val commit =
                    ToolCalls.call(
                        SOURCE_CONTROL,
                    ) { definitions.commitStrategyFile(repository, command.app, content, "$title\n\n$body") }
                states.forEach { hardRefresh(it.scope) }
                StrategyChangeResult(command.strategy, twoStep, StrategyChangeMode.COMMIT, commit, null, warnings)
            } else {
                val branch = "telos/strategy/${command.app}-${command.strategy.name.lowercase()}-${command.requestId.take(SHORT)}"
                val path = "apps/${command.app}/values-strategy.yaml"
                val url = ToolCalls.call(SOURCE_CONTROL) { definitions.propose(repository, branch, mapOf(path to content), title, body) }
                StrategyChangeResult(command.strategy, twoStep, StrategyChangeMode.PULL_REQUEST, null, url, warnings)
            }
        log.info(
            "배포 전략 변경 tenant={} app={} strategy={} twoStep={} mode={} quotaWarnings={} requestId={}",
            command.tenant,
            command.app,
            command.strategy,
            twoStep,
            result.mode,
            warnings.size,
            command.requestId,
        )
        return result
    }

    /** 최선 노력. 실패해도 커밋은 끝났으므로 요청을 실패시키지 않는다(Argo CD 는 다음 주기 비교에서 따라온다) */
    private fun hardRefresh(scope: DeliveryScope) {
        try {
            if (!refresher.hardRefresh(scope)) log.warn("전략 커밋 뒤 hard refresh 대상 없음 scope={}", scope)
        } catch (
            @Suppress("TooGenericExceptionCaught") e: RuntimeException,
        ) {
            log.warn("전략 커밋 뒤 hard refresh 실패 scope={} summary={}", scope, ToolFailures.summary(e))
        }
    }

    /**
     * detach 전 사전조건: 안정 버전이 아닌 소유 ReplicaSet 이 남아 있으면 거부한다. 조회 실패(ToolApiException)는 runtime 역할의 ToolApiFailedException(502)으로 올린다.
     * 확인할 수 없는 경우(포트·조회 클러스터·stableRS 없음)는 거부하지 않고 경고를 돌려준다. 확인했으면 null
     */
    private fun requireScaledDown(
        scope: DeliveryScope,
        observed: ObservedRollout,
    ): QuotaWarning? {
        val name = observed.target?.name ?: return null
        val stable = observed.view.stableRevision
        val unverified = { reason: String -> QuotaWarning.scaleDownUnverified(scope.environment, reason) }
        if (stable == null) return unverified("안정 버전을 알 수 없어 이전 버전 Pod 정리 여부를 확인하지 못했습니다")
        val port = replicaSets ?: return unverified("런타임 조회가 꺼져 있어 이전 버전 Pod 정리 여부를 확인하지 못했습니다")
        val remaining =
            ToolCalls.call(RUNTIME) { port.remaining(scope, name, "$name-$stable") }
                ?: return unverified("이 환경의 런타임 조회 클러스터가 없어 이전 버전 Pod 정리 여부를 확인하지 못했습니다")
        if (remaining.isNotEmpty()) {
            log.info(
                "전략 변경 거부: 이전 버전 Pod 정리 대기 tenant={} app={} environment={} replicaSets={}",
                scope.tenant,
                scope.app,
                scope.environment,
                remaining,
            )
            throw RolloutScaleDownPendingException(scope.environment, remaining)
        }
        return null
    }

    /** 경고만 만든다. 조회 실패도 진행을 막지 않고 "확인 못함" 으로 남긴다 (PD-D7) */
    private fun quotaWarnings(scope: DeliveryScope): List<QuotaWarning> {
        val port = quotas ?: return listOf(QuotaWarning.unverified(scope.environment, "런타임 조회가 꺼져 있어 쿼터를 확인하지 못했습니다"))
        val capacity =
            try {
                port.capacity(scope)
            } catch (e: ToolApiException) {
                log.warn("블루그린 쿼터 조회 실패 scope={} summary={}", scope, ToolFailures.summary(e))
                val reason = if (e.status == FORBIDDEN) "조회 권한이 없습니다" else "조회에 실패했습니다"
                return listOf(QuotaWarning.unverified(scope.environment, "$reason (HTTP ${e.status})"))
            } ?: return listOf(QuotaWarning.unverified(scope.environment, "이 환경의 런타임 조회 클러스터가 없습니다"))
        return BlueGreenQuota.check(scope.environment, capacity.workload, capacity.quotas)
    }

    private companion object {
        val log = LoggerFactory.getLogger(ChangeDeliveryStrategyUseCase::class.java)
        const val BASE = "main"
        const val SERVICE = "service"
        const val SHORT = 7
        const val FORBIDDEN = 403
    }
}
