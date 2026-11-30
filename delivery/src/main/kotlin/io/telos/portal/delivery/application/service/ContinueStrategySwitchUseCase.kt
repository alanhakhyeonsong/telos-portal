package io.telos.portal.delivery.application.service

import io.telos.portal.delivery.DeliveryPollEnabled
import io.telos.portal.delivery.application.port.inbound.strategy.ContinueStrategySwitchInPort
import io.telos.portal.delivery.application.port.inbound.strategy.StrategySwitchReport
import io.telos.portal.delivery.application.port.outbound.cd.AppRefreshOutPort
import io.telos.portal.delivery.application.port.outbound.cd.AppSyncState
import io.telos.portal.delivery.application.port.outbound.cd.SyncStateOutPort
import io.telos.portal.delivery.application.port.outbound.rollout.RolloutStateOutPort
import io.telos.portal.delivery.application.port.outbound.scm.AppDefinitionOutPort
import io.telos.portal.delivery.application.port.outbound.scm.StrategyFile
import io.telos.portal.delivery.application.service.support.DeployEnvPolicy
import io.telos.portal.delivery.application.service.support.StrategyFiles
import io.telos.portal.delivery.application.service.support.ToolFailures
import io.telos.portal.delivery.domain.model.AppName
import io.telos.portal.delivery.domain.model.CanaryPreset
import io.telos.portal.delivery.domain.model.DeliveryScope
import io.telos.portal.delivery.domain.model.DeliveryStrategy
import io.telos.portal.delivery.domain.model.GitRepository
import io.telos.portal.delivery.domain.model.HealthStatus
import io.telos.portal.delivery.domain.model.StrategySwitch
import io.telos.portal.delivery.domain.model.StrategySwitchStage
import io.telos.portal.delivery.domain.model.SyncStatus
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import java.time.Clock

/**
 * 점진 → 롤링 전환 2단계 (계획서 핵심 로직 1-5, ADR 0035 실측 8·9: 한 번에 바꾸면 약 2초 엔드포인트 0개).
 * 기본 브랜치의 values-strategy.yaml 이 detach: true 인 앱만 본다. 앱의 모든 환경이
 *  1) 그 파일이 detach 인 리비전으로 Synced·Healthy 이고 2) 앱 Service selector 에 Rollouts 해시가 없으면
 * 파일을 workload.strategy: RollingUpdate 로 쓴다(지우지 않는다). 쓰는 방식은 전략 변경과 같다(모두 자동 배포 환경이면 커밋, 아니면 PR).
 * 2단계를 커밋했으면 환경마다 Application 을 hard refresh 한다(최선 노력, 전략 변경과 같은 이유, PR 이면 부르지 않는다).
 * 1단계에서 10분이 지나도 못 가면 STRATEGY_SWITCH_STALLED 로 경고를 남기고(조회 응답에도 같은 값) 계속 기다린다.
 * 앱마다 기본 브랜치 파일을 한 번 읽는다(주기마다 앱 수만큼 GitHub 호출, PoC 규모에서 허용한다)
 */
@Service
@DeliveryPollEnabled
class ContinueStrategySwitchUseCase(
    private val syncStates: SyncStateOutPort,
    private val rollouts: RolloutStateOutPort,
    private val definitions: AppDefinitionOutPort,
    private val refresher: AppRefreshOutPort,
    private val deployEnvPolicy: DeployEnvPolicy,
    private val clock: Clock = Clock.systemUTC(),
) : ContinueStrategySwitchInPort {
    override fun continueSwitches(): StrategySwitchReport {
        var advanced = 0
        var stalled = 0
        val apps = syncStates.applications().groupBy { it.scope.tenant to it.scope.app }
        for ((key, states) in apps) {
            try {
                when (advance(key.second, states)) {
                    Outcome.ADVANCED -> advanced++
                    Outcome.STALLED -> stalled++
                    Outcome.WAITING, Outcome.NONE -> Unit
                }
            } catch (
                @Suppress("TooGenericExceptionCaught") e: RuntimeException,
            ) {
                log.warn("전략 전환 확인 실패 tenant={} app={} summary={}", key.first, key.second, ToolFailures.summary(e))
            }
        }
        return StrategySwitchReport(advanced, stalled)
    }

    private fun advance(
        app: AppName,
        states: List<AppSyncState>,
    ): Outcome {
        val repository = states.first().repository
        val file = definitions.strategyFile(repository, app, BASE) ?: return Outcome.NONE
        if (!file.detach) return Outcome.NONE
        if (states.all { ready(repository, app, it) }) {
            return if (write(repository, app, states)) Outcome.ADVANCED else Outcome.WAITING
        }
        val switch = StrategySwitch.of(file.requestedAt, clock.instant())
        if (switch.stage == StrategySwitchStage.STRATEGY_SWITCH_STALLED) {
            log.warn(
                "전략 전환 멈춤 code={} tenant={} app={} requestedAt={}",
                switch.stage,
                states.first().scope.tenant,
                app,
                file.requestedAt,
            )
            return Outcome.STALLED
        }
        return Outcome.WAITING
    }

    /** 1단계 리비전으로 Synced·Healthy 이고 Service 가 Rollouts 해시를 놓았다(Service 가 없으면 놓은 것으로 본다) */
    private fun ready(
        repository: GitRepository,
        app: AppName,
        state: AppSyncState,
    ): Boolean {
        val revision = state.revision ?: return false
        if (state.sync != SyncStatus.SYNCED || state.health != HealthStatus.HEALTHY) return false
        if (definitions.strategyFile(repository, app, revision.value)?.detach != true) return false
        return rollouts.serviceSelectorHashed(state.scope) != true
    }

    private fun write(
        repository: GitRepository,
        app: AppName,
        states: List<AppSyncState>,
    ): Boolean {
        val content = StrategyFiles.render(rolling())
        val title = "strategy($app): RollingUpdate (2/2)"
        val body = "점진 → 롤링 전환 2단계. 모든 환경이 1단계(detach)로 동기화됐고 Service 가 Rollouts 해시를 놓았다 (Telos 포털, ADR 0035)"
        if (states.all(deployEnvPolicy::deployEnv)) {
            val commit = definitions.commitStrategyFile(repository, app, content, "$title\n\n$body")
            log.info("전략 전환 2단계 커밋 app={} commit={}", app, commit)
            states.forEach { hardRefresh(it.scope) }
            return true
        }
        val branch = "telos/strategy/$app-rolling"
        // 2단계 PR 이 이미 열려 있다(병합을 기다린다)
        if (definitions.proposals(repository, branch).any { it.open }) return false
        // 앞서 병합·닫힌 같은 이름 브랜치가 남아 있으면 PR 을 만들 수 없다
        definitions.deleteBranch(repository, branch)
        val url = definitions.propose(repository, branch, mapOf("apps/$app/values-strategy.yaml" to content), title, body)
        log.info("전략 전환 2단계 PR app={} url={}", app, url)
        return true
    }

    /** 최선 노력. 실패해도 커밋은 끝났으므로 전환을 실패로 세지 않는다 */
    private fun hardRefresh(scope: DeliveryScope) {
        try {
            if (!refresher.hardRefresh(scope)) log.warn("전략 커밋 뒤 hard refresh 대상 없음 scope={}", scope)
        } catch (
            @Suppress("TooGenericExceptionCaught") e: RuntimeException,
        ) {
            log.warn("전략 커밋 뒤 hard refresh 실패 scope={} summary={}", scope, ToolFailures.summary(e))
        }
    }

    private fun rolling(): StrategyFile = StrategyFiles.direct(DeliveryStrategy.ROLLING, CanaryPreset.STANDARD, true)

    private enum class Outcome { ADVANCED, STALLED, WAITING, NONE }

    private companion object {
        val log = LoggerFactory.getLogger(ContinueStrategySwitchUseCase::class.java)
        const val BASE = "main"
    }
}
