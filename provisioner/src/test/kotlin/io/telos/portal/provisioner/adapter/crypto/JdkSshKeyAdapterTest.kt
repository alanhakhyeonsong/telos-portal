package io.telos.portal.provisioner.adapter.crypto

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldStartWith
import io.telos.portal.provisioner.adapter.crypto.jdkOut.JdkSshKeyAdapter
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermissions

class JdkSshKeyAdapterTest {
    private val keys = JdkSshKeyAdapter()

    @TempDir
    lateinit var tmp: File

    private fun sshKeygen(): String? = listOf("/usr/bin/ssh-keygen", "/opt/homebrew/bin/ssh-keygen").firstOrNull { File(it).canExecute() }

    private fun run(vararg cmd: String): String {
        val p = ProcessBuilder(*cmd).redirectErrorStream(true).start()
        val out = p.inputStream.bufferedReader().readText()
        p.waitFor() shouldBe 0
        return out
    }

    @Test
    fun `만든 키의 공개키를 개인키에서 다시 얻는다`() {
        val pair = keys.generate("telos-local-argocd (read-only)")
        pair.privateKey shouldStartWith "-----BEGIN OPENSSH PRIVATE KEY-----\n"
        pair.publicKey shouldStartWith "ssh-ed25519 AAAAC3NzaC1lZDI1NTE5"
        keys.publicKeyOf(pair.privateKey) shouldBe pair.publicKey
        pair.toString().contains("PRIVATE") shouldBe false
    }

    @Test
    fun `ssh-keygen 이 읽고 같은 공개키를 낸다 (호환성)`() {
        val bin = sshKeygen()
        assumeTrue(bin != null, "ssh-keygen 없음")
        val pair = keys.generate("c")
        val f = File(tmp, "k")
        f.writeText(pair.privateKey)
        Files.setPosixFilePermissions(f.toPath(), PosixFilePermissions.fromString("rw-------"))
        run(bin!!, "-y", "-f", f.path)
            .trim()
            .split(" ")
            .take(2)
            .joinToString(" ") shouldBe pair.publicKey
    }

    @Test
    fun `ssh-keygen 이 만든 키(Ansible 임시 역할과 같은 방식)에서 공개키를 얻는다`() {
        val bin = sshKeygen()
        assumeTrue(bin != null, "ssh-keygen 없음")
        val f = File(tmp, "g")
        run(bin!!, "-q", "-t", "ed25519", "-N", "", "-C", "telos-local-ci-publish (write)", "-f", f.path)
        val expected =
            File(tmp, "g.pub")
                .readText()
                .trim()
                .split(" ")
                .take(2)
                .joinToString(" ")
        keys.publicKeyOf(f.readText()) shouldBe expected
        keys.publicKeyOf(f.readText().trimEnd()) shouldBe expected // KV 에 끝 줄바꿈 없이 들어간 경우
    }

    @Test
    fun `OpenSSH 형식이 아니면 거부한다`() {
        shouldThrow<IllegalArgumentException> { keys.publicKeyOf("-----BEGIN RSA PRIVATE KEY-----\nAAAA\n-----END RSA PRIVATE KEY-----") }
    }
}
