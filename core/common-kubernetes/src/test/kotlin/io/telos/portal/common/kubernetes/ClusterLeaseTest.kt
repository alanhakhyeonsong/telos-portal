package io.telos.portal.common.kubernetes

import io.fabric8.kubernetes.client.server.mock.KubernetesCrudDispatcher
import io.fabric8.kubernetes.client.server.mock.KubernetesMockServer
import io.fabric8.mockwebserver.Context
import io.fabric8.mockwebserver.MockWebServer
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant

/**
 * 적용 잠금 Lease (계획 provisioner-in-cluster, Lease telos-provisioner-apply). fabric8 CRUD 목 서버로 get·create·update 흐름을 본다.
 * 보유자는 pod:<이름> 또는 local:<사용자>, 만료 전에는 같은 이름이어도 다시 잡지 않는다
 */
class ClusterLeaseTest {
    private val server = KubernetesMockServer(Context(), MockWebServer(), HashMap(), KubernetesCrudDispatcher(), false)
    private lateinit var client: ClusterClient
    private val ns = "app-platform-portal-provisioner"
    private val name = "telos-provisioner-apply"
    private val duration = Duration.ofSeconds(120)
    private val t0 = Instant.parse("2026-11-28T00:00:00Z")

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

    private fun acquire(
        holder: String,
        at: Instant,
    ) = client.acquireLease(ns, name, holder, duration, at)

    @Test
    fun `없으면 만들어 잡고, 다른 보유자는 보유자 이름을 받는다`() {
        acquire("pod:portal-provisioner-1", t0) shouldBe null
        acquire("local:alice", t0.plusSeconds(10)) shouldBe "pod:portal-provisioner-1"
    }

    @Test
    fun `같은 보유자 이름이어도 만료 전에는 다시 잡지 않는다`() {
        acquire("local:alice", t0) shouldBe null
        acquire("local:alice", t0.plusSeconds(10)) shouldBe "local:alice"
    }

    @Test
    fun `놓으면 다른 보유자가 잡는다`() {
        acquire("pod:a", t0) shouldBe null
        client.releaseLease(ns, name, "pod:a")
        acquire("local:alice", t0.plusSeconds(1)) shouldBe null
        // 다른 보유자의 Lease 는 놓지 않는다
        client.releaseLease(ns, name, "pod:a")
        acquire("pod:b", t0.plusSeconds(2)) shouldBe "local:alice"
    }

    @Test
    fun `만료되면(갱신 없이 기간이 지나면) 다른 보유자가 잡는다`() {
        acquire("pod:a", t0) shouldBe null
        acquire("pod:b", t0.plusSeconds(121)) shouldBe null
        client.renewLease(ns, name, "pod:a", t0.plusSeconds(122)) shouldBe false
    }

    @Test
    fun `갱신하면 만료가 늦춰진다`() {
        acquire("pod:a", t0) shouldBe null
        client.renewLease(ns, name, "pod:a", t0.plusSeconds(100)) shouldBe true
        acquire("pod:b", t0.plusSeconds(150)) shouldBe "pod:a"
        acquire("pod:b", t0.plusSeconds(221)) shouldBe null
    }

    @Test
    fun `kubeconfig 본문에 컨텍스트가 없으면 만들지 않는다`() {
        val kubeconfig =
            """
            apiVersion: v1
            kind: Config
            clusters:
            - name: telos-nhncloud-alpha-kr1
              cluster: { server: "https://10.0.0.1:6443" }
            users:
            - name: telos-nhncloud-alpha-kr1
              user: { token: "t" }
            contexts:
            - name: telos-nhncloud-alpha-kr1
              context: { cluster: telos-nhncloud-alpha-kr1, user: telos-nhncloud-alpha-kr1 }
            """.trimIndent()
        ClusterClient.fromKubeconfigText(kubeconfig, "telos-nhncloud-alpha-kr1").close()
        shouldThrow<IllegalArgumentException> {
            ClusterClient.fromKubeconfigText(
                kubeconfig,
                "telos-nhncloud-mgmt-kr1",
            )
        }.message shouldContain
            "telos-nhncloud-mgmt-kr1"
    }
}
