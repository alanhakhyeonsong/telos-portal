package io.telos.portal.delivery.application

import io.telos.portal.common.http.ToolApiException
import io.telos.portal.delivery.application.port.outbound.cd.AppRefreshOutPort
import io.telos.portal.delivery.application.port.outbound.cd.AppSyncState
import io.telos.portal.delivery.application.port.outbound.cd.SyncStateOutPort
import io.telos.portal.delivery.application.port.outbound.rollout.ObservedRollout
import io.telos.portal.delivery.application.port.outbound.rollout.RolloutActionOutPort
import io.telos.portal.delivery.application.port.outbound.rollout.RolloutStateOutPort
import io.telos.portal.delivery.application.port.outbound.rollout.RolloutTarget
import io.telos.portal.delivery.application.port.outbound.scm.AppDefinitionOutPort
import io.telos.portal.delivery.application.port.outbound.scm.Proposal
import io.telos.portal.delivery.application.port.outbound.scm.StrategyFile
import io.telos.portal.delivery.application.port.outbound.workload.RolloutReplicaSetsOutPort
import io.telos.portal.delivery.domain.model.AppName
import io.telos.portal.delivery.domain.model.CommitSha
import io.telos.portal.delivery.domain.model.DeliveryFixtures
import io.telos.portal.delivery.domain.model.DeliveryScope
import io.telos.portal.delivery.domain.model.DeliveryStrategy
import io.telos.portal.delivery.domain.model.EnvironmentId
import io.telos.portal.delivery.domain.model.GitRepository
import io.telos.portal.delivery.domain.model.HealthStatus
import io.telos.portal.delivery.domain.model.RolloutPhase
import io.telos.portal.delivery.domain.model.RolloutView
import io.telos.portal.delivery.domain.model.SyncStatus
import io.telos.portal.delivery.domain.model.TenantId

/** 점진 배포 유스케이스 시험의 가짜 포트 (value class 인자라 MockK any() 대신 람다·맵으로 답한다, CLAUDE.md §7) */
object RolloutFakes {
    val REPO = GitRepository("o", "telos-gitops-team-a")
    val TEAM = TenantId("team-a")
    val WEB = AppName("web")
    val ALPHA = DeliveryScope(TEAM, WEB, EnvironmentId("alpha"))
    val BETA = DeliveryScope(TEAM, WEB, EnvironmentId("beta"))
    val REV = CommitSha("e".repeat(40))

    /** view() 의 안정 ReplicaSet 해시. Rollout 이름은 target() 의 web 이라 안정 ReplicaSet 은 web-6d4f8 */
    const val STABLE = "6d4f8"

    fun state(
        scope: DeliveryScope,
        deployEnv: Boolean? = null,
        sync: SyncStatus = SyncStatus.SYNCED,
        health: HealthStatus = HealthStatus.HEALTHY,
        revision: CommitSha? = REV,
    ) = AppSyncState(scope, REPO, revision, sync, health, false, DeliveryFixtures.at(0), deployEnv)

    fun view(
        strategy: DeliveryStrategy,
        phase: RolloutPhase,
        detached: Boolean = false,
        stableRevision: String? = STABLE,
    ) = RolloutView(
        strategy,
        detached,
        phase,
        false,
        1,
        5,
        20,
        20,
        null,
        null,
        null,
        "img@sha256:old",
        "img@sha256:new",
        null,
        stableRevision = stableRevision,
    )

    fun target(scope: DeliveryScope) =
        RolloutTarget("${scope.tenant}-${scope.app}-${scope.environment}", "app-team-a-web", "web", "v1alpha1")

    class Sync(
        var states: List<AppSyncState>,
    ) : SyncStateOutPort {
        override fun applications() = states

        override fun application(name: String): AppSyncState? = null

        override fun application(scope: DeliveryScope): AppSyncState? = states.firstOrNull { it.scope == scope }
    }

    /** 전략 커밋 뒤 hard refresh 기록. failure 가 있으면 도구 실패를 던진다 */
    class Refresher(
        var failure: Int? = null,
    ) : AppRefreshOutPort {
        val refreshed = mutableListOf<DeliveryScope>()

        override fun hardRefresh(scope: DeliveryScope): Boolean {
            failure?.let { throw ToolApiException("GET", "/api/v1/applications/x", it) }
            refreshed += scope
            return true
        }
    }

    class Rollouts : RolloutStateOutPort {
        val observed = mutableMapOf<DeliveryScope, ObservedRollout?>()
        val hashed = mutableMapOf<DeliveryScope, Boolean?>()
        var failure: Int? = null

        /** 다시 읽을 때(액션 뒤) 줄 관찰. 없으면 처음 것 */
        val next = mutableMapOf<DeliveryScope, ObservedRollout?>()
        var reads = 0

        override fun rollout(scope: DeliveryScope): ObservedRollout? {
            failure?.let { throw ToolApiException("GET", "/api/v1/applications/x/resource", it) }
            reads++
            return if (reads > 1 && scope in next) next[scope] else observed[scope]
        }

        override fun serviceSelectorHashed(scope: DeliveryScope): Boolean? = hashed[scope]
    }

    /** 환경별로 남은 ReplicaSet 이름을 준다. 맵에 없는 환경은 조회 클러스터 없음(null). failure 가 있으면 도구 실패를 던진다 */
    class ReplicaSets(
        val remaining: MutableMap<DeliveryScope, List<String>> = mutableMapOf(),
        var failure: Int? = null,
    ) : RolloutReplicaSetsOutPort {
        val calls = mutableListOf<Triple<DeliveryScope, String, String>>()

        override fun remaining(
            scope: DeliveryScope,
            rollout: String,
            stableReplicaSet: String,
        ): List<String>? {
            calls += Triple(scope, rollout, stableReplicaSet)
            failure?.let { throw ToolApiException("GET", "/apis/apps/v1/namespaces/x/replicasets", it) }
            return remaining[scope]
        }
    }

    class Actions(
        var available: Boolean = true,
        var result: Boolean = true,
    ) : RolloutActionOutPort {
        val calls = mutableListOf<Pair<RolloutTarget, String>>()

        override fun available() = available

        override fun run(
            target: RolloutTarget,
            toolAction: String,
        ): Boolean {
            calls += target to toolAction
            return result
        }
    }

    class Definitions : AppDefinitionOutPort {
        var workload: String? = null
        var chart: String? = "0.5.0"
        var chartFailure: Int? = null

        /** ref(브랜치·커밋) → 전략 파일 */
        val files = mutableMapOf<String, StrategyFile>()
        val commits = mutableListOf<Pair<String, String>>()
        val proposed = mutableListOf<Triple<String, Map<String, String>, String>>()
        val open = mutableSetOf<String>()
        val deleted = mutableListOf<String>()
        var writeFailure: Int? = null

        override fun appDefined(
            repository: GitRepository,
            app: AppName,
        ) = true

        override fun proposals(
            repository: GitRepository,
            branch: String,
        ) = if (branch in open) listOf(Proposal("https://github.com/o/r/pull/9", true, false)) else emptyList()

        override fun deleteBranch(
            repository: GitRepository,
            branch: String,
        ): Boolean {
            deleted += branch
            return false
        }

        override fun propose(
            repository: GitRepository,
            branch: String,
            files: Map<String, String>,
            title: String,
            body: String,
        ): String {
            writeFailure?.let { throw ToolApiException("POST", "/repos/o/r/git/commits", it) }
            proposed += Triple(branch, files, title)
            return "https://github.com/o/r/pull/${proposed.size}"
        }

        override fun chartVersion(
            repository: GitRepository,
            app: AppName,
        ): String? {
            chartFailure?.let { throw ToolApiException("GET", "/repos/o/r/contents/apps/web/app.yaml", it) }
            return chart
        }

        override fun workloadType(
            repository: GitRepository,
            app: AppName,
        ) = workload

        override fun strategyFile(
            repository: GitRepository,
            app: AppName,
            ref: String,
        ) = files[ref]

        override fun commitStrategyFile(
            repository: GitRepository,
            app: AppName,
            content: String,
            message: String,
        ): CommitSha {
            writeFailure?.let { throw ToolApiException("PUT", "/repos/o/r/contents", it) }
            commits += content to message
            return CommitSha("c".repeat(40))
        }
    }
}
