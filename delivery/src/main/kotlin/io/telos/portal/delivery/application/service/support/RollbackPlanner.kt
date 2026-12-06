package io.telos.portal.delivery.application.service.support

import io.telos.portal.delivery.domain.exception.NoRollbackTargetException
import io.telos.portal.delivery.domain.model.CommitSha
import io.telos.portal.delivery.domain.model.DeliveryRecord
import io.telos.portal.delivery.domain.model.DeliveryStatus
import org.springframework.stereotype.Component

/**
 * 롤백 대상 고르기 (design.md §3.11.3 롤백: 이전 deployed 기록의 digest). 같은 범위(팀·앱·환경)의 최근 기록에서 고른다.
 * - 지금 배포 중인 커밋 = DeliveryRecord.current (재동기화 대기가 아닌 DEPLOYED 중 동기화 관찰이 가장 최근인 것)
 * - 후보 = 그 밖의 DEPLOYED 기록 중 GitOps 반영 리비전을 아는 것(그 리비전의 값 파일로 되돌린다)
 * - 기록은 빌드 단위다(FX-D1). 같은 커밋의 재빌드도 따로 후보이고, 같은 커밋 새 빌드의 정지·중단도 Git 앞섬이다
 * - 지정이 없으면 지금 것보다 먼저 본 후보 중 가장 최근, 지정이 있으면 후보 안에 있어야 한다(빌드 번호를 함께 지정하면 그 빌드,
 *   아니면 그 커밋의 가장 최근 후보). 없으면 NoRollbackTargetException(409)
 * - 단, 지금 것보다 나중에 관찰된 Git 앞섬 기록이 있으면 Git 은 그 커밋을 가리키고 클러스터는 지금 것에 머문다. 이때는 지금 것도 후보이고
 *   기본 대상이며, 앞섬 기록 자체는 후보가 아니다(Git 이 이미 가리킨다). 앞섬 기록은 둘이다
 *   - 진행 중(GITOPS_APPLIED)·DEGRADED: 새 빌드의 점진 배포 정지·중단(ADR 0035 PD-D8, 중단 직후에는 아직 GITOPS_APPLIED 다)
 *   - 재동기화 대기 DEPLOYED: 이전 빌드로 되돌린 롤백 커밋이 점진 배포 단계에서 정지·중단됐다(lessons-log 2026-12-06)
 *   그 롤백이 다시 동기화되면 지금 것의 관찰이 더 새로워져 이 규칙은 끝난다
 */
@Component
class RollbackPlanner {
    fun target(
        records: List<DeliveryRecord>,
        requested: CommitSha?,
        requestedBuild: Long? = null,
    ): DeliveryRecord {
        val deployed = records.filter { it.status == DeliveryStatus.DEPLOYED }
        val current = DeliveryRecord.current(records) ?: throw NoRollbackTargetException("지금 배포된 기록이 없습니다")
        val ahead =
            if (current.gitops == null) {
                emptySet()
            } else {
                records.filter { gitAheadKind(it) && it.gitops != null && it.observedAt > current.observedAt }.map { it.key }.toSet()
            }
        val gitAhead = ahead.isNotEmpty()
        val candidates =
            deployed
                .filter { (gitAhead || it.key != current.key) && it.key !in ahead && it.gitops != null }
                .sortedByDescending { it.firstSeenAt }
        if (gitAhead && requested == null) return current
        if (requested != null) {
            return candidates.firstOrNull {
                it.key.commitSha == requested &&
                    (requestedBuild == null || it.key.buildNumber == requestedBuild)
            }
                ?: throw NoRollbackTargetException("지정한 커밋은 되돌릴 수 있는 이전 배포가 아닙니다")
        }
        return candidates.firstOrNull { it.firstSeenAt < current.firstSeenAt }
            ?: throw NoRollbackTargetException("되돌릴 이전 배포가 없습니다")
    }

    private fun gitAheadKind(r: DeliveryRecord) = r.status in GIT_AHEAD || r.resyncPending

    private companion object {
        val GIT_AHEAD = setOf(DeliveryStatus.GITOPS_APPLIED, DeliveryStatus.DEGRADED)
    }
}
