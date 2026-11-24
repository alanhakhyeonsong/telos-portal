package io.telos.portal.delivery.application.port.outbound.cd

import io.telos.portal.delivery.domain.model.EnvironmentId
import io.telos.portal.delivery.domain.model.GitRepository

/** 팀 GitOps 저장소와 배포 대상 환경(프로젝트에 적힌 순서) */
data class TenantProject(
    val gitopsRepository: GitRepository,
    val environments: List<EnvironmentId>,
)
