package io.telos.portal.delivery.application.port.outbound.scm

import io.telos.portal.delivery.domain.model.AppName
import io.telos.portal.delivery.domain.model.CommitSha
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

    /** 기본 브랜치의 apps/<app>/app.yaml 의 chart.version (표준 앱 차트 버전). 파일이나 키가 없으면 null */
    fun chartVersion(
        repository: GitRepository,
        app: AppName,
    ): String?

    /** 기본 브랜치의 apps/<app>/values.yaml 의 workload.type. 파일이나 키가 없으면 null(차트 기본 service) */
    fun workloadType(
        repository: GitRepository,
        app: AppName,
    ): String?

    /** ref(브랜치 또는 커밋 SHA)의 apps/<app>/values-strategy.yaml. 파일이 없으면 null. 형식이 틀리면(YAML 아님) null 이고 경고를 남긴다 */
    fun strategyFile(
        repository: GitRepository,
        app: AppName,
        ref: String,
    ): StrategyFile?

    /**
     * 기본 브랜치의 apps/<app>/values-strategy.yaml 을 content 로 만들거나 바꾸는 커밋을 만들고 커밋 SHA 를 준다.
     * 그사이 파일이 바뀌었으면 ToolApiException(409·422)
     */
    fun commitStrategyFile(
        repository: GitRepository,
        app: AppName,
        content: String,
        message: String,
    ): CommitSha
}
