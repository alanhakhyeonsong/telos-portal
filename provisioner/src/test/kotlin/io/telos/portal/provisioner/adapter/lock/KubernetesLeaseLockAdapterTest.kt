package io.telos.portal.provisioner.adapter.lock

import io.fabric8.kubernetes.client.server.mock.KubernetesCrudDispatcher
import io.fabric8.kubernetes.client.server.mock.KubernetesMockServer
import io.fabric8.mockwebserver.Context
import io.fabric8.mockwebserver.MockWebServer
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import io.telos.portal.common.kubernetes.ClusterClient
import io.telos.portal.provisioner.adapter.cluster.kubernetesOut.ClusterClients
import io.telos.portal.provisioner.adapter.common.config.ProvisionerToolsProperties
import io.telos.portal.provisioner.adapter.lock.kubernetesOut.KubernetesLeaseLockAdapter
import io.telos.portal.provisioner.domain.exception.ProvisionerUnavailableException
import io.telos.portal.provisioner.domain.exception.ReconcileInProgressException
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/**
 * 적용 잠금 Lease 어댑터 (계획 provisioner-in-cluster 구현 계약: app-platform-portal-provisioner/telos-provisioner-apply).
 * 로컬 실행과 클러스터 안 Pod 가 같은 Lease 를 두고 다툰다. CRUD 목 서버로 get·create·update 흐름을 본다
 */
class KubernetesLeaseLockAdapterTest {
    private val server = KubernetesMockServer(Context(), MockWebServer(), HashMap(), KubernetesCrudDispatcher(), false)
    private lateinit var clients: ClusterClients

    @BeforeEach
    fun start() {
        server.init()
        clients = ClusterClients.fixed(mapOf("mgmt-kr1" to ClusterClient(server.createClient())))
    }

    @AfterEach
    fun stop() {
        clients.close()
        server.destroy()
    }

    private fun adapter(holder: String) =
        KubernetesLeaseLockAdapter(
            clients,
            ProvisionerToolsProperties(
                openbaoUrl = "http://127.0.0.1:1",
                harborUrl = "http://127.0.0.1:2",
                keycloakUrl = "http://127.0.0.1:3",
                clusters = mapOf("mgmt-kr1" to "in-cluster"),
                settings = ProvisionerToolsProperties.Settings(managementCluster = "mgmt-kr1"),
                lease = ProvisionerToolsProperties.Lease(enabled = true, holder = holder),
            ),
        )

    private fun holderOnServer(): String? =
        server
            .createClient()
            .leases()
            .inNamespace(KubernetesLeaseLockAdapter.NAMESPACE)
            .withName(KubernetesLeaseLockAdapter.NAME)
            .get()
            ?.spec
            ?.holderIdentity

    @Test
    fun `클러스터 안 Pod 가 잡고 있으면 로컬 실행은 보유자와 함께 거부되고, 놓은 뒤에는 잡는다`() {
        val pod = adapter("pod:portal-provisioner-7c9f")
        val local = adapter("local:alice")
        val held = pod.acquire()
        holderOnServer() shouldBe "pod:portal-provisioner-7c9f"
        shouldThrow<ReconcileInProgressException> { local.acquire() }.holder shouldBe "pod:portal-provisioner-7c9f"
        held.close()
        holderOnServer() shouldBe null
        local.acquire().use { holderOnServer() shouldBe "local:alice" }
        // 두 번 놓아도 된다
        held.close()
        holderOnServer() shouldBe null
    }

    @Test
    fun `Lease API 를 쓰지 못하면(권한·연결) 503 PROVISIONER_UNAVAILABLE 이다`() {
        val broken =
            KubernetesLeaseLockAdapter(
                ClusterClients.fixed(mapOf("mgmt-kr1" to ClusterClient(server.createClient()))).also { server.destroy() },
                ProvisionerToolsProperties(
                    openbaoUrl = "http://127.0.0.1:1",
                    harborUrl = "http://127.0.0.1:2",
                    keycloakUrl = "http://127.0.0.1:3",
                    clusters = mapOf("mgmt-kr1" to "x"),
                    settings = ProvisionerToolsProperties.Settings(managementCluster = "mgmt-kr1"),
                    lease = ProvisionerToolsProperties.Lease(enabled = true, holder = "pod:a"),
                ),
            )
        shouldThrow<ProvisionerUnavailableException> { broken.acquire() }
    }
}
