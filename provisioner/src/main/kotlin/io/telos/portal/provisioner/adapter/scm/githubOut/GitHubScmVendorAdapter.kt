package io.telos.portal.provisioner.adapter.scm.githubOut

import io.telos.portal.common.github.GitHubAppClient
import io.telos.portal.provisioner.ProvisionerEnabled
import io.telos.portal.provisioner.application.port.outbound.scm.DeployKey
import io.telos.portal.provisioner.application.port.outbound.scm.NewDeployKey
import io.telos.portal.provisioner.application.port.outbound.scm.ScmInstallation
import io.telos.portal.provisioner.application.port.outbound.scm.ScmRepository
import io.telos.portal.provisioner.application.port.outbound.scm.ScmVendorOutPort
import org.springframework.stereotype.Component
import java.util.concurrent.ConcurrentHashMap

/** GitHub App 으로 저장소에 연결한다 (ADR 0022). 설치 ID 는 저장소별 조회 결과를 실행 동안만 기억한다. */
@Component
@ProvisionerEnabled
class GitHubScmVendorAdapter(
    private val client: GitHubAppClient,
) : ScmVendorOutPort {
    private val installations = ConcurrentHashMap<ScmRepository, Long>()

    override fun findInstallation(repo: ScmRepository): ScmInstallation? =
        (installations[repo] ?: client.findInstallation(repo.owner, repo.name)?.also { installations[repo] = it })?.let(::ScmInstallation)

    override fun isBranchProtected(
        repo: ScmRepository,
        branch: String,
    ): Boolean = client.isBranchProtected(installationOf(repo), repo.owner, repo.name, branch)

    override fun listDeployKeys(repo: ScmRepository): List<DeployKey> =
        client.listDeployKeys(installationOf(repo), repo.owner, repo.name).map { DeployKey(it.id, it.title, it.key, it.readOnly) }

    override fun addDeployKey(
        repo: ScmRepository,
        key: NewDeployKey,
    ): DeployKey =
        client
            .addDeployKey(installationOf(repo), repo.owner, repo.name, key.title, key.publicKey, key.readOnly)
            .let { DeployKey(it.id, it.title, it.key, it.readOnly) }

    /** Git HTTPS 읽기용 설치 토큰 (JGit 어댑터가 쓴다) */
    override fun gitAccessToken(repo: ScmRepository): String = client.token(installationOf(repo))

    private fun installationOf(repo: ScmRepository): Long =
        requireNotNull(findInstallation(repo)?.id) { "프로비저너 App 이 ${repo.owner}/${repo.name} 에 설치되지 않았다" }
}
