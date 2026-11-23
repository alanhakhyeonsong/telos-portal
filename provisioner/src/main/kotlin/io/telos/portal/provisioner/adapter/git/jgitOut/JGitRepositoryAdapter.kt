package io.telos.portal.provisioner.adapter.git.jgitOut

import io.telos.portal.common.git.GitReader
import io.telos.portal.provisioner.ProvisionerEnabled
import io.telos.portal.provisioner.application.port.outbound.git.GitRepositoryOutPort
import io.telos.portal.provisioner.application.port.outbound.git.RepositoryRef
import io.telos.portal.provisioner.application.port.outbound.scm.ScmRepository
import io.telos.portal.provisioner.application.port.outbound.scm.ScmVendorOutPort
import org.eclipse.jgit.transport.CredentialsProvider
import org.eclipse.jgit.transport.UsernamePasswordCredentialsProvider
import org.springframework.stereotype.Component

/**
 * 원하는 상태 읽기 (JGit). GitHub SSH 주소는 HTTPS 로 바꾸고 프로비저너 App 설치 토큰으로 읽는다(사용자 x-access-token).
 * 프로비저너는 SSH 키를 갖지 않는다 (ADR 0022).
 */
@Component
@ProvisionerEnabled
class JGitRepositoryAdapter(
    private val scm: ScmVendorOutPort,
) : GitRepositoryOutPort {
    private val reader = GitReader(::credentials)
    private val githubHost = GITHUB_HOST

    override fun readFile(
        repo: RepositoryRef,
        path: String,
    ): String? = reader.readFile(httpsUrl(repo.url), repo.branch, path)

    override fun listFiles(
        repo: RepositoryRef,
        path: String,
    ): List<String> = reader.listFiles(httpsUrl(repo.url), repo.branch, path)

    override fun listDirectories(
        repo: RepositoryRef,
        path: String,
    ): List<String> = reader.listDirectories(httpsUrl(repo.url), repo.branch, path)

    fun httpsUrl(url: String): String {
        if (!url.startsWith("git@$githubHost:")) return url
        val repo = ScmRepository.fromUrl(url)
        return "https://$githubHost/${repo.owner}/${repo.name}.git"
    }

    private fun credentials(url: String): CredentialsProvider? =
        if (url.startsWith("https://$githubHost/")) {
            UsernamePasswordCredentialsProvider("x-access-token", scm.gitAccessToken(ScmRepository.fromUrl(url)))
        } else {
            null
        }

    private companion object {
        const val GITHUB_HOST = "github.com"
    }
}
