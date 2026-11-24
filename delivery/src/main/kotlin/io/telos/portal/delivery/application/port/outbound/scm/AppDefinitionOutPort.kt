package io.telos.portal.delivery.application.port.outbound.scm

import io.telos.portal.delivery.domain.model.AppName
import io.telos.portal.delivery.domain.model.GitRepository

/** 테넌트 GitOps 저장소의 앱 정의(apps/<app>/) 쓰기 (source-control 역할, 포털 GitHub App). 도구 호출이 실패하면 ToolApiException */
interface AppDefinitionOutPort {
    /** 기본 브랜치(main)에 apps/<app>/app.yaml 이 있으면 true */
    fun appDefined(
        repository: GitRepository,
        app: AppName,
    ): Boolean

    /** 그 브랜치에서 연 PR, 최근 것부터 */
    fun proposals(
        repository: GitRepository,
        branch: String,
    ): List<Proposal>

    /** 브랜치를 지운다. 없으면 false */
    fun deleteBranch(
        repository: GitRepository,
        branch: String,
    ): Boolean

    /** 기본 브랜치 위에 파일들을 커밋 하나로 만든 새 브랜치와 기본 브랜치로 가는 PR 을 만들고 주소를 준다. 브랜치가 이미 있으면 ToolApiException(422) */
    fun propose(
        repository: GitRepository,
        branch: String,
        files: Map<String, String>,
        title: String,
        body: String,
    ): String
}
