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
 * - 지정이 없으면 지금 것보다 먼저 본 후보 중 가장 최근, 지정이 있으면 후보 안에 있어야 한다. 없으면 NoRollbackTargetException(409)
 */
@Component
class RollbackPlanner {
    fun target(
        records: List<DeliveryRecord>,
        requested: CommitSha?,
    ): DeliveryRecord {
        val deployed = records.filter { it.status == DeliveryStatus.DEPLOYED }
        val current =
            deployed.maxByOrNull { it.sync?.observedAt ?: it.updatedAt }
                ?: throw NoRollbackTargetException("지금 배포된 기록이 없습니다")
        val candidates = deployed.filter { it.key != current.key && it.gitops != null }.sortedByDescending { it.firstSeenAt }
        if (requested != null) {
            return candidates.firstOrNull { it.key.commitSha == requested }
                ?: throw NoRollbackTargetException("지정한 커밋은 되돌릴 수 있는 이전 배포가 아닙니다")
        }
        return candidates.firstOrNull { it.firstSeenAt < current.firstSeenAt }
            ?: throw NoRollbackTargetException("되돌릴 이전 배포가 없습니다")
    }
}
