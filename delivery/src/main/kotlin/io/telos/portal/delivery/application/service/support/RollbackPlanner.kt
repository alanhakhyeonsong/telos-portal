package io.telos.portal.delivery.application.service.support

import io.telos.portal.delivery.domain.exception.NoRollbackTargetException
import io.telos.portal.delivery.domain.model.CommitSha
import io.telos.portal.delivery.domain.model.DeliveryRecord
import io.telos.portal.delivery.domain.model.DeliveryStatus
import org.springframework.stereotype.Component

/**
 * 롤백 대상 고르기 (design.md §3.11.3 롤백: 이전 deployed 기록의 digest). 같은 범위(팀·앱·환경)의 최근 기록에서 고른다.
 * - 지금 배포 중인 커밋 = 동기화 관찰이 가장 최근인 DEPLOYED 기록
 * - 후보 = 그 밖의 DEPLOYED 기록 중 GitOps 반영 리비전을 아는 것(그 리비전의 값 파일로 되돌린다)
 * - 기록은 빌드 단위다(FX-D1). 같은 커밋의 재빌드도 따로 후보이고, 같은 커밋 새 빌드의 정지·중단도 Git 앞섬이다
 * - 지정이 없으면 지금 것보다 먼저 본 후보 중 가장 최근, 지정이 있으면 후보 안에 있어야 한다(빌드 번호를 함께 지정하면 그 빌드,
 *   아니면 그 커밋의 가장 최근 후보). 없으면 NoRollbackTargetException(409)
 * - 단, 지금 것보다 나중에 관찰된 진행 중(GITOPS_APPLIED)·DEGRADED 기록이 있으면 Git 은 그 커밋을 가리키고 클러스터는 지금 것에 머문다
 *   (점진 배포 정지·중단, ADR 0035 PD-D8: 중단 직후에는 아직 GITOPS_APPLIED 다). 이때는 지금 것도 후보이고 기본 대상이다.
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
        val current =
            deployed.maxByOrNull(::observed)
                ?: throw NoRollbackTargetException("지금 배포된 기록이 없습니다")
        val gitAhead =
            current.gitops != null &&
                records.any { it.status in GIT_AHEAD && it.gitops != null && observed(it) > observed(current) }
        val candidates =
            deployed.filter { (gitAhead || it.key != current.key) && it.gitops != null }.sortedByDescending { it.firstSeenAt }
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

    private fun observed(r: DeliveryRecord) = r.sync?.observedAt ?: r.updatedAt

    private companion object {
        val GIT_AHEAD = setOf(DeliveryStatus.GITOPS_APPLIED, DeliveryStatus.DEGRADED)
    }
}
