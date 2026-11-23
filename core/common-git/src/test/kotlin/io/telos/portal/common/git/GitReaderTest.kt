package io.telos.portal.common.git

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import org.eclipse.jgit.api.Git
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class GitReaderTest {
    @TempDir
    lateinit var tmp: File

    private fun remote(): String {
        val work = File(tmp, "work")
        Git.init().setDirectory(work).setInitialBranch("main").call().use { git ->
            File(work, "tenants").mkdirs()
            File(work, "tenants/team-a.yaml").writeText("id: team-a\n")
            File(work, "apps/sample-app").mkdirs()
            File(work, "apps/sample-app/app.yaml").writeText("owners: [team-a]\n")
            File(work, "apps/other").mkdirs()
            File(work, "apps/other/app.yaml").writeText("owners: [team-a]\n")
            File(work, "apps/README.md").writeText("x")
            git.add().addFilepattern(".").call()
            git
                .commit()
                .setMessage("init")
                .setAuthor("t", "t@telos.invalid")
                .setCommitter("t", "t@telos.invalid")
                .call()
        }
        val bare = File(tmp, "remote.git")
        Git
            .cloneRepository()
            .setURI(work.toURI().toString())
            .setDirectory(bare)
            .setBare(true)
            .call()
            .close()
        return bare.toURI().toString()
    }

    @Test
    fun `원격 브랜치의 파일을 읽는다`() {
        GitReader().readFile(remote(), "main", "tenants/team-a.yaml") shouldBe "id: team-a\n"
    }

    @Test
    fun `없는 파일과 디렉토리 경로는 null 이다`() {
        val url = remote()
        GitReader().readFile(url, "main", "tenants/none.yaml") shouldBe null
        GitReader().readFile(url, "main", "apps") shouldBe null
    }

    @Test
    fun `디렉토리 아래 디렉토리 이름만 정렬해 돌려준다`() {
        val url = remote()
        GitReader().listDirectories(url, "main", "apps") shouldBe listOf("other", "sample-app")
        GitReader().listDirectories(url, "main", "none") shouldBe emptyList()
    }

    @Test
    fun `없는 브랜치는 실패한다`() {
        shouldThrow<Exception> { GitReader().readFile(remote(), "nope", "tenants/team-a.yaml") }
    }

    @Test
    fun `디렉토리 아래 파일 이름만 돌려준다`() {
        val url = remote()
        GitReader().listFiles(url, "main", "apps") shouldBe listOf("README.md")
        GitReader().listFiles(url, "main", "tenants") shouldBe listOf("team-a.yaml")
    }
}
