package io.telos.portal.delivery.application.port.inbound.platform

import io.telos.portal.delivery.domain.model.EnvironmentId
import io.telos.portal.delivery.domain.model.GitRepository
import io.telos.portal.delivery.domain.model.TenantId

/** 테넌트 한 줄: 팀 GitOps 저장소, 배포할 수 있는 환경, GitOps 도구에 있는 앱 수(환경과 상관없이 앱 이름 기준) */
data class TenantOverview(
    val tenant: TenantId,
    val gitopsRepository: GitRepository,
    val environments: List<EnvironmentId>,
    val apps: Int,
)
