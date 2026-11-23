package io.telos.portal.common.git

import org.eclipse.jgit.api.Git
import org.eclipse.jgit.lib.Constants
import org.eclipse.jgit.lib.FileMode
import org.eclipse.jgit.lib.Repository
import org.eclipse.jgit.revwalk.RevWalk
import org.eclipse.jgit.transport.CredentialsProvider
import org.eclipse.jgit.treewalk.TreeWalk
import java.nio.file.Files

/**
 * 원격 브랜치 읽기 (JGit, ADR 0018 GitRepositoryOutPort 구현 바탕). 호출마다 얕은 bare clone 을 임시 디렉토리에 만들고 지운다.
 * 자격 증명은 호출자가 저장소 주소별로 준다 (GitHub 는 설치 토큰, 사용자 x-access-token).
 */
class GitReader(
    private val credentials: (String) -> CredentialsProvider? = { null },
) {
    fun readFile(
        url: String,
        branch: String,
        path: String,
    ): String? =
        withHead(url, branch) { repo, walk ->
            TreeWalk.forPath(repo, path, walk.tree)?.use { tw ->
                if (tw.getFileMode(0) == FileMode.TREE) null else String(repo.open(tw.getObjectId(0)).bytes, Charsets.UTF_8)
            }
        }

    fun listDirectories(
        url: String,
        branch: String,
        path: String,
    ): List<String> = list(url, branch, path, FileMode.TREE)

    fun listFiles(
        url: String,
        branch: String,
        path: String,
    ): List<String> = list(url, branch, path, FileMode.REGULAR_FILE)

    private fun list(
        url: String,
        branch: String,
        path: String,
        mode: FileMode,
    ): List<String> =
        withHead(url, branch) { repo, walk ->
            val dir = TreeWalk.forPath(repo, path, walk.tree) ?: return@withHead emptyList()
            dir.use {
                if (it.getFileMode(0) != FileMode.TREE) return@withHead emptyList()
                TreeWalk(repo).use { children ->
                    children.addTree(it.getObjectId(0))
                    children.isRecursive = false
                    buildList { while (children.next()) if (children.getFileMode(0) == mode) add(children.nameString) }.sorted()
                }
            }
        }

    private fun <T> withHead(
        url: String,
        branch: String,
        block: (Repository, org.eclipse.jgit.revwalk.RevCommit) -> T,
    ): T {
        val dir = Files.createTempDirectory("telos-git-")
        try {
            Git
                .cloneRepository()
                .setURI(url)
                .setBare(true)
                .setDirectory(dir.toFile())
                .setBranchesToClone(listOf(Constants.R_HEADS + branch))
                .setBranch(Constants.R_HEADS + branch)
                .setDepth(1)
                .setCredentialsProvider(credentials(url))
                .call()
                .use { git ->
                    val repo = git.repository
                    val id = requireNotNull(repo.resolve(Constants.R_HEADS + branch)) { "브랜치가 없다: $branch" }
                    RevWalk(repo).use { rw -> return block(repo, rw.parseCommit(id)) }
                }
        } finally {
            dir.toFile().deleteRecursively()
        }
    }
}
