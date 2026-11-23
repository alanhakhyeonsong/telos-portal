package io.telos.portal.common.kubernetes

import io.fabric8.kubernetes.client.server.mock.KubernetesMockServer
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

/** server-side apply 요청 계약: PATCH apply-patch+yaml, fieldManager=telos-provisioner, force, dryRun */
class ClusterClientTest {
    private val server = KubernetesMockServer(false)
    private lateinit var client: ClusterClient

    private val path = "/api/v1/namespaces/telos-build-a/configmaps/telos-build-sources"
    private val manifest =
        mapOf(
            "apiVersion" to "v1",
            "kind" to "ConfigMap",
            "metadata" to mapOf("name" to "telos-build-sources", "namespace" to "telos-build-a"),
            "data" to mapOf("REGISTRY_PROJECT" to "a"),
        )

    private fun cm(
        value: String,
        rv: String,
    ) = """{"apiVersion":"v1","kind":"ConfigMap","metadata":{"name":"telos-build-sources","namespace":"telos-build-a",
          "resourceVersion":"$rv","managedFields":[{"manager":"m$rv"}]},"data":{"REGISTRY_PROJECT":"$value"}}"""

    @BeforeEach
    fun start() {
        server.init()
        client = ClusterClient(server.createClient())
    }

    @AfterEach
    fun stop() {
        client.close()
        server.destroy()
    }

    @Test
    fun `없던 리소스는 CREATED 이고 SSA 요청 모양을 지킨다`() {
        server
            .expect()
            .get()
            .withPath(path)
            .andReturn(404, "")
            .once()
        server
            .expect()
            .patch()
            .withPath("$path?fieldManager=telos-provisioner&force=true")
            .andReturn(200, cm("a", "1"))
            .once()
        client.apply(manifest, dryRun = false) shouldBe ApplyResult.CREATED
        server.takeRequest(1, TimeUnit.SECONDS) // GET
        val patch = server.takeRequest(1, TimeUnit.SECONDS)!!
        patch.method shouldBe "PATCH"
        patch.getHeader("Content-Type")!! shouldContain "application/apply-patch+yaml"
        patch.path shouldBe "$path?fieldManager=telos-provisioner&force=true"
    }

    @Test
    fun `관리 필드·버전만 바뀌면 UNCHANGED, 값이 바뀌면 UPDATED`() {
        server
            .expect()
            .get()
            .withPath(path)
            .andReturn(200, cm("a", "1"))
            .times(2)
        server
            .expect()
            .patch()
            .withPath("$path?fieldManager=telos-provisioner&force=true")
            .andReturn(200, cm("a", "2"))
            .once()
        client.apply(manifest, dryRun = false) shouldBe ApplyResult.UNCHANGED
        server
            .expect()
            .patch()
            .withPath("$path?fieldManager=telos-provisioner&force=true")
            .andReturn(200, cm("b", "3"))
            .once()
        client.apply(manifest, dryRun = false) shouldBe ApplyResult.UPDATED
    }

    @Test
    fun `dryRun 은 서버 dry-run 으로 보낸다`() {
        server
            .expect()
            .get()
            .withPath(path)
            .andReturn(200, cm("a", "1"))
            .once()
        server
            .expect()
            .patch()
            .withPath("$path?fieldManager=telos-provisioner&dryRun=All&force=true")
            .andReturn(200, cm("b", "1"))
            .once()
        client.apply(manifest, dryRun = true) shouldBe ApplyResult.UPDATED
    }

    @Test
    fun `네임스페이스 존재 확인`() {
        server
            .expect()
            .get()
            .withPath(
                "/api/v1/namespaces/app-a-x",
            ).andReturn(200, """{"apiVersion":"v1","kind":"Namespace","metadata":{"name":"app-a-x"}}""")
            .once()
        server
            .expect()
            .get()
            .withPath("/api/v1/namespaces/none")
            .andReturn(404, "")
            .once()
        client.namespaceExists("app-a-x") shouldBe true
        client.namespaceExists("none") shouldBe false
    }

    @Test
    fun `바뀐 경로만 고른다`() {
        ClusterClient.diffPaths(
            mapOf("metadata" to mapOf("labels" to mapOf("a" to "1", "b" to "2")), "data" to mapOf("x" to "1")),
            mapOf("metadata" to mapOf("labels" to mapOf("a" to "9", "b" to "2")), "data" to mapOf("x" to "1", "y" to "2")),
        ) shouldBe listOf("data.y", "metadata.labels.a")
    }
}
