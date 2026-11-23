package io.telos.portal.provisioner.application.port.outbound.scm

/** 소스·GitOps 저장소 벤더 API (ADR 0018, 0022). 1차 구현은 GitHub App. */
interface ScmVendorOutPort {
    /** 프로비저너 App 이 이 저장소에 설치돼 있으면 설치 정보, 아니면 null (SCM_APP_NOT_INSTALLED) */
    fun findInstallation(repo: ScmRepository): ScmInstallation?

    fun isBranchProtected(
        repo: ScmRepository,
        branch: String,
    ): Boolean

    fun listDeployKeys(repo: ScmRepository): List<DeployKey>

    /** 이 저장소를 Git(HTTPS)로 읽고 쓸 단기 토큰. 벤더가 발급하고 호출자는 저장하지 않는다 */
    fun gitAccessToken(repo: ScmRepository): String

    fun addDeployKey(
        repo: ScmRepository,
        key: NewDeployKey,
    ): DeployKey
}
