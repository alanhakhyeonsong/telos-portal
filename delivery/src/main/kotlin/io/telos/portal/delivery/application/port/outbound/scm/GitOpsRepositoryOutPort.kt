package io.telos.portal.delivery.application.port.outbound.scm

import io.telos.portal.delivery.domain.model.CommitSha
import io.telos.portal.delivery.domain.model.DeliveryScope
import io.telos.portal.delivery.domain.model.GitRepository

/**
 * 테넌트 GitOps 저장소(source-control 역할) 읽기. 이미지 값 파일 apps/<app>/envs/<env>/values-image.yaml 의 trace.sourceSha 로
 * 리비전에 담긴 소스 커밋을 알고(design.md §4.4.1), 커밋 포함 관계로 밀려난 배포를 안다
 */
interface GitOpsRepositoryOutPort {
    /** 그 리비전의 이미지 값. 파일이 없거나 trace 가 없으면 null. 도구 호출이 실패하면 ToolApiException */
    fun deployedImage(
        repository: GitRepository,
        scope: DeliveryScope,
        revision: CommitSha,
    ): DeployedImage?

    /** revision 이 commit 을 포함하면(같거나 뒤) true. 어느 한쪽 커밋이 없으면 false. 도구 호출이 실패하면 ToolApiException */
    fun includes(
        repository: GitRepository,
        revision: CommitSha,
        commit: CommitSha,
    ): Boolean

    /** 그 리비전의 이미지 값 파일 원문. 없으면 null */
    fun imageFile(
        repository: GitRepository,
        scope: DeliveryScope,
        revision: CommitSha,
    ): String?

    /** 기본 브랜치(main)의 이미지 값 파일을 content 로 바꾸는 커밋을 만들고 커밋 SHA 를 준다. 그사이 파일이 바뀌었으면 ToolApiException(409) */
    fun commitImageFile(
        repository: GitRepository,
        scope: DeliveryScope,
        content: String,
        message: String,
    ): CommitSha

    /** 새 브랜치에 같은 변경을 커밋하고 기본 브랜치로 PR 을 만들어 주소를 준다 */
    fun proposeImageFile(
        repository: GitRepository,
        scope: DeliveryScope,
        branch: String,
        content: String,
        title: String,
        body: String,
    ): String
}
