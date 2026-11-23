package io.telos.portal.authz.adapter

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.kotest.matchers.string.shouldContain
import io.telos.portal.authz.adapter.policy.fileOut.FilePolicySourceAdapter
import io.telos.portal.authz.application.support.PolicyFixtures
import io.telos.portal.authz.domain.exception.InvalidPolicyException
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import kotlin.io.path.copyTo
import kotlin.io.path.createDirectories
import kotlin.io.path.name
import kotlin.io.path.writeText

class FilePolicySourceAdapterTest {
    private val fixture: Path = Paths.get(javaClass.getResource("/iam")!!.toURI())

    @Test
    fun `작업 사본 모양(roles·bindings 하위 디렉토리)을 읽으면 첫 판 역할·바인딩과 같다`() {
        val set = FilePolicySourceAdapter(fixture).read()
        set.roles shouldBe PolicyFixtures.roles
        set.bindings.sortedBy { it.name } shouldBe PolicyFixtures.set().bindings.sortedBy { it.name }
        set.revision.length shouldBe 12
    }

    @Test
    fun `ConfigMap 마운트 모양(평평한 키, 데이터 링크)도 같은 결과와 revision`(
        @TempDir tmp: Path,
    ) {
        val data = tmp.resolve("..2026_11_24_00_00_00.1").createDirectories()
        Files.walk(fixture).use { s -> s.filter { Files.isRegularFile(it) }.toList() }.forEach { it.copyTo(data.resolve(it.name)) }
        Files.createSymbolicLink(tmp.resolve("..data"), data.fileName)
        Files.list(data).use { s -> s.toList() }.forEach { Files.createSymbolicLink(tmp.resolve(it.name), Paths.get("..data", it.name)) }
        val flat = FilePolicySourceAdapter(tmp).read()
        val nested = FilePolicySourceAdapter(fixture).read()
        flat.roles shouldBe nested.roles
        flat.revision shouldBe nested.revision
    }

    @Test
    fun `내용이 바뀌면 revision 이 바뀐다`(
        @TempDir tmp: Path,
    ) {
        Files.walk(fixture).use { s -> s.filter { Files.isRegularFile(it) }.toList() }.forEach { it.copyTo(tmp.resolve(it.name)) }
        val before = FilePolicySourceAdapter(tmp).read().revision
        tmp.resolve("team-b.yaml").writeText(
            tmp
                .resolve("team-b.yaml")
                .toFile()
                .readText()
                .replace("outsider", "someone"),
        )
        FilePolicySourceAdapter(tmp).read().revision shouldNotBe before
    }

    @Test
    fun `형식 오류는 InvalidPolicyException`(
        @TempDir tmp: Path,
    ) {
        fun fails(
            content: String,
            expected: String,
        ) {
            tmp.toFile().listFiles()!!.forEach { it.delete() }
            tmp.resolve("x.yaml").writeText(content)
            shouldThrow<InvalidPolicyException> { FilePolicySourceAdapter(tmp).read() }.message!! shouldContain expected
        }
        fails("apiVersion: v1\nkind: Role\nmetadata: { name: a }\n", "apiVersion")
        fails("apiVersion: iam.telos.io/v1\nkind: Secret\nmetadata: { name: a }\n", "알 수 없는 kind")
        fails("apiVersion: iam.telos.io/v1\nkind: Role\nmetadata: { name: A_B }\nstatements: []\n", "metadata.name")
        fails(
            "apiVersion: iam.telos.io/v1\nkind: Role\nmetadata: { name: a }\nstatements:\n  - { effect: Maybe, actions: [x:y], resources: [trn:telos:*:*:*/*] }\n",
            "effect",
        )
        fails(
            "apiVersion: iam.telos.io/v1\nkind: Role\nmetadata: { name: a }\nstatements:\n  - { effect: Allow, actions: [x:y], resources: [arn:aws:s3] }\n",
            "TRN",
        )
        fails(
            "apiVersion: iam.telos.io/v1\nkind: PolicyBinding\nmetadata: { name: b }\ntenant: Bad_T\nbindings: [{ role: viewer }]\n",
            "tenant",
        )
        shouldThrow<InvalidPolicyException> { FilePolicySourceAdapter(tmp.resolve("none")).read() }
    }
}
