package io.telos.portal.delivery.application.port.outbound.scm

import io.telos.portal.delivery.domain.model.GitRepository

/** 포털 GitHub App 이 저장소에 닿는지 (팀 등록 상태의 GitOps 저장소 단계). 저장소 생성·App 설치는 사람이 한다(ADR 0022) */
interface RepositoryAccessOutPort {
    /** 포털 App 의 그 저장소 설치 조회가 성공하면 true, 404(저장소 없음 또는 미설치)면 false. 그 밖의 실패는 ToolApiException */
    fun portalAppInstalled(repository: GitRepository): Boolean
}
