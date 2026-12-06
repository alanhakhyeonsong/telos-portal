package io.telos.portal.delivery.application.service.support

import io.telos.portal.delivery.DeliveryPollEnabled
import io.telos.portal.delivery.application.port.inbound.observe.ObserveOutcome
import io.telos.portal.delivery.application.port.outbound.cd.AppSyncState
import io.telos.portal.delivery.application.port.outbound.ci.CiBuild
import io.telos.portal.delivery.application.port.outbound.ci.CiBuildOutPort
import io.telos.portal.delivery.application.port.outbound.ci.CiDeployment
import io.telos.portal.delivery.application.port.outbound.record.DeliveryRecordOutPort
import io.telos.portal.delivery.application.port.outbound.scm.DeployedImage
import io.telos.portal.delivery.application.port.outbound.scm.GitOpsRepositoryOutPort
import io.telos.portal.delivery.domain.model.AppName
import io.telos.portal.delivery.domain.model.BuildFinished
import io.telos.portal.delivery.domain.model.BuildStarted
import io.telos.portal.delivery.domain.model.CommitSha
import io.telos.portal.delivery.domain.model.DeliveryKey
import io.telos.portal.delivery.domain.model.DeliveryObservation
import io.telos.portal.delivery.domain.model.DeliveryStatus
import io.telos.portal.delivery.domain.model.GitOpsApplied
import io.telos.portal.delivery.domain.model.Superseded
import io.telos.portal.delivery.domain.model.SyncObserved
import io.telos.portal.delivery.domain.model.SyncStatus
import org.springframework.stereotype.Component

/**
 * 앱(팀·앱·환경) 하나의 기록을 도구의 실제 상태로 맞춘다 (design.md §3.11.3). 주기 조회와 이벤트 수신이 함께 쓴다.
 * 1. CI 자동 배포 환경이면 최근 빌드에서 빌드 시작·끝, GitOps 반영(빌드가 남긴 배포 결과)을 관찰한다
 * 기록은 빌드 단위다(커밋 + 빌드 번호, FX-D1).
 * 2. GitOps 도구가 동기화한 리비전의 이미지 값 파일로 배포된 소스 커밋과 빌드(trace.buildId 끝 번호)를 찾아 그 기록 하나에 동기화를 관찰한다.
 *    빌드 번호를 읽지 못하면(손으로 고친 값 파일) 그 커밋의 가장 새 빌드 기록이다
 * 3. 동기화가 끝났으면, 동기화된 리비전이 자기 GitOps 커밋을 포함하는데도 배포되지 않은(다른 소스 커밋이 배포된) 기록을 SUPERSEDED 로 끝낸다.
 *    뒤 커밋이 먼저 배포된 경우, 같은 커밋 재빌드가 앞 빌드를 밀어낸 경우, GitOps 되돌리기(revert)를 함께 다룬다. 동기화가 아직 그 커밋에 닿지 않았으면 포함하지 않으므로 끝내지 않는다
 * 자기 CI Job 이 없고 같은 팀 다른 앱의 빌드가 이미지를 함께 게시하는 앱(alsoPublish)은 1 에서 게시한 앱의 빌드를 본다(BuildPublishers).
 * 그 빌드 중 이 앱의 값 파일도 쓴(deploy.json apps) 끝난 빌드만 이 앱의 기록이다. 진행 중·실패·다른 앱에만 쓴 빌드는 넣지 않는다
 *    (진행 중에 연 기록은 끝난 뒤 이 앱 것이 아니면 BUILDING·BUILD_SUCCEEDED 로 영영 남는다. 진행은 게시한 앱의 빌드 탭에서 본다).
 * 배포 전(동기화 리비전 없음)이면 1 만 한다. 첫 빌드의 진행은 기록하고, 동기화 관찰은 첫 리비전이 생긴 뒤에 한다
 * 관찰은 멱등이다(같은 관찰을 다시 넣어도 바뀌지 않는다). 그래서 매번 최근 창 전체를 다시 넣는다. 반환값은 바뀐 기록 수다
 */
@Component
@DeliveryPollEnabled
class DeliveryReconciler(
    private val builds: CiBuildOutPort,
    private val gitops: GitOpsRepositoryOutPort,
    private val records: DeliveryRecordOutPort,
    private val recorder: DeliveryRecorder,
    private val settings: PollSettings,
    private val deployEnvPolicy: DeployEnvPolicy,
) {
    fun reconcile(target: AppSyncState): Int {
        var changed = 0
        val scope = target.scope
        val revision = target.revision
        // 값 파일은 빌드 관찰 앞에서 읽는다. 게시한 앱(trace.buildId)을 알아야 어느 Job 의 빌드를 볼지 정한다
        val image = revision?.let { deployedImage(target, it) }
        if (deployEnvPolicy.deployEnv(target)) {
            val builder = BuildPublishers.publisher(scope.tenant, settings.ciBranch, image?.buildId) ?: scope.app
            // 옛 빌드부터 넣어 같은 커밋의 재빌드가 뒤에 반영되게 한다. 관찰마다 기록을 한 번 읽는다(창이 작다: buildWindow)
            for (build in recentBuilds(target, builder).sortedBy { it.number }) {
                val key = DeliveryKey(scope, build.sourceSha, build.number)
                changed += observations(build, target, builder).count { recorder.record(key, it) != ObserveOutcome.IGNORED }
            }
        }
        if (revision == null || image == null) return changed
        val deployed = deployedKey(target, image)
        val sync = SyncObserved(revision, target.sync, target.health, target.operationFailed, target.observedAt)
        if (recorder.record(deployed, sync) != ObserveOutcome.IGNORED) changed++
        if (target.sync == SyncStatus.SYNCED && !target.operationFailed) changed += supersede(deployed, target, revision)
        return changed
    }

    private fun deployedImage(
        target: AppSyncState,
        revision: CommitSha,
    ): DeployedImage? = ToolCalls.call(ToolCalls.SOURCE_CONTROL) { gitops.deployedImage(target.repository, target.scope, revision) }

    private fun recentBuilds(
        target: AppSyncState,
        builder: AppName,
    ): List<CiBuild> = ToolCalls.call(ToolCalls.CI_ENGINE) { builds.recentBuilds(target.scope.tenant, builder, settings.buildWindow) }

    private fun observations(
        build: CiBuild,
        target: AppSyncState,
        builder: AppName,
    ): List<DeliveryObservation> {
        if (builder != target.scope.app && !publishedHere(build, target)) return emptyList()
        if (build.result == null || build.finishedAt == null) return listOf(BuildStarted(build.number, build.startedAt))
        val finished = BuildFinished(build.number, build.result, build.image, build.finishedAt, build.startedAt)
        val applied =
            build.deployment
                ?.takeIf { it.environment == target.scope.environment && published(it, builder, target.scope.app) }
                ?.let { GitOpsApplied(it.gitopsCommit, build.finishedAt) }
        return listOfNotNull(finished, applied)
    }

    /** 끝난 빌드가 이 환경에서 이 앱의 값 파일을 썼나 (함께 게시되는 앱의 기록 대상 판정) */
    private fun publishedHere(
        build: CiBuild,
        target: AppSyncState,
    ): Boolean {
        val deployment = build.deployment ?: return false
        return build.finishedAt != null && deployment.environment == target.scope.environment && target.scope.app in deployment.apps
    }

    /** 그 배포 커밋이 이 앱의 값 파일을 썼나. apps 가 비면(alsoPublish 아님) 빌드 Job 의 앱 하나만 썼다 */
    private fun published(
        deployment: CiDeployment,
        builder: AppName,
        app: AppName,
    ): Boolean = if (deployment.apps.isEmpty()) builder == app else app in deployment.apps

    /** 동기화된 리비전에 포함됐지만 배포되지 않은 GitOps 반영 기록을 끝낸다. 기록마다 포함 관계를 한 번 묻는다(결과는 어댑터가 기억한다) */
    private fun supersede(
        deployed: DeliveryKey,
        target: AppSyncState,
        revision: CommitSha,
    ): Int =
        records
            .list(deployed.scope, settings.supersedeWindow, null)
            .filter { it.status == DeliveryStatus.GITOPS_APPLIED && it.key != deployed }
            .filter { r ->
                r.gitops?.let { ToolCalls.call(ToolCalls.SOURCE_CONTROL) { gitops.includes(target.repository, revision, it.revision) } }
                    ?: false
            }.count { recorder.record(it.key, Superseded(deployed, target.observedAt)) != ObserveOutcome.IGNORED }

    /** 동기화된 값 파일이 가리키는 기록의 키. 빌드 번호를 읽지 못하면 그 커밋의 가장 새 기록(없으면 빌드 번호 없는 키) */
    private fun deployedKey(
        target: AppSyncState,
        image: DeployedImage,
    ): DeliveryKey {
        val scope = target.scope
        val number = BuildPublishers.buildNumber(scope.tenant, settings.ciBranch, image.buildId)
        if (number != null) return DeliveryKey(scope, image.sourceSha, number)
        return records.latest(scope, image.sourceSha)?.key ?: DeliveryKey(scope, image.sourceSha)
    }
}
