package io.telos.portal.provisioner.application.port.outbound.scm

/** 소스·GitOps 저장소 벤더 API (ADR 0018, 0022). 1차 구현은 GitHub App. */
interface ScmVendorOutPort {
    /** 프로비저너 App 이 이 저장소에 설치돼 있으면 설치 정보, 아니면 null (SCM_APP_NOT_INSTALLED) */
    fun findInstallation(repo: ScmRepository): ScmInstallation?

    /** branch 에 보호 규칙이 있으면 true (GitOps 저장소는 보호 브랜치여야 한다, BRANCH_NOT_PROTECTED) */
    fun branchProtected(
        repo: ScmRepository,
        branch: String,
    ): Boolean

    /** 저장소 deploy key 목록 (공개키 본문 포함, 주석 없음) */
    fun listDeployKeys(repo: ScmRepository): List<DeployKey>

    /** 이 저장소를 Git(HTTPS)로 읽고 쓸 단기 토큰. 벤더가 발급하고 호출자는 저장하지 않는다 */
    fun gitAccessToken(repo: ScmRepository): String

    /** deploy key 를 더한다. 호출자가 listDeployKeys 로 같은 공개키가 없음을 먼저 확인한다 */
    fun addDeployKey(
        repo: ScmRepository,
        key: NewDeployKey,
    ): DeployKey
}
