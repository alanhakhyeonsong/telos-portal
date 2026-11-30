package io.telos.portal.bridge

import io.fabric8.kubernetes.api.model.Quantity
import io.fabric8.kubernetes.api.model.ResourceQuotaBuilder
import io.fabric8.kubernetes.api.model.apps.DeploymentBuilder
import io.fabric8.kubernetes.client.KubernetesClient
import io.fabric8.kubernetes.client.server.mock.EnableKubernetesMockClient
import io.fabric8.kubernetes.client.server.mock.KubernetesMockServer
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import io.telos.portal.common.http.ToolApiException
import io.telos.portal.common.kubernetes.ClusterReader
import io.telos.portal.delivery.domain.model.AppName
import io.telos.portal.delivery.domain.model.DeliveryScope
import io.telos.portal.delivery.domain.model.EnvironmentId
import io.telos.portal.delivery.domain.model.TenantId
import io.telos.portal.runtime.adapter.common.config.RuntimeClusters
import org.junit.jupiter.api.Test
import java.math.BigDecimal

private val scope = DeliveryScope(TenantId("team-a"), AppName("web"), EnvironmentId("alpha"))
private const val NS = "app-team-a-web"

/** 블루그린 쿼터 브리지: 앱 네임스페이스 app-<tenant>-<app> 의 쿼터·워크로드를 런타임 조회 클라이언트로 읽는다 (fabric8 목 서버, CRUD) */
@EnableKubernetesMockClient(crud = true)
class RuntimeQuotaAdapterTest {
    lateinit var client: KubernetesClient
    private val ns = NS

    @Test
    fun `쿼터와 Deployment 를 읽어 넘긴다, 그 환경 클러스터가 없으면 null`() {
        client
            .resourceQuotas()
            .inNamespace(ns)
            .resource(
                ResourceQuotaBuilder()
                    .withNewMetadata()
                    .withName("q")
                    .withNamespace(ns)
                    .endMetadata()
                    .withNewStatus()
                    .addToHard("pods", Quantity("4"))
                    .addToUsed("pods", Quantity("2"))
                    .endStatus()
                    .build(),
            ).create()
        client
            .apps()
            .deployments()
            .inNamespace(ns)
            .resource(
                DeploymentBuilder()
                    .withNewMetadata()
                    .withName("web")
                    .withNamespace(ns)
                    .endMetadata()
                    .withNewSpec()
                    .withReplicas(2)
                    .withNewTemplate()
                    .withNewSpec()
                    .addNewContainer()
                    .withName("app")
                    .withNewResources()
                    .addToRequests("cpu", Quantity("100m"))
                    .endResources()
                    .endContainer()
                    .endSpec()
                    .endTemplate()
                    .endSpec()
                    .build(),
            ).create()
        val adapter = RuntimeQuotaAdapter(RuntimeClusters(mapOf("alpha" to ClusterReader(client))))
        val capacity = adapter.capacity(scope)!!
        capacity.quotas
            .single()
            .hard["pods"]!!
            .compareTo(BigDecimal(4)) shouldBe 0
        capacity.workload!!.replicas shouldBe 2
        capacity.workload!!.cpuPerPod.compareTo(BigDecimal("0.1")) shouldBe 0
        adapter.capacity(scope.copy(environment = EnvironmentId("beta"))).shouldBeNull()
    }
}

/** 권한 없음은 403 ToolApiException (fabric8 목 서버, 기대 응답) */
@EnableKubernetesMockClient
class RuntimeQuotaAdapterForbiddenTest {
    lateinit var server: KubernetesMockServer
    lateinit var client: KubernetesClient
    private val ns = NS

    @Test
    fun `쿼터 조회 권한이 없으면 403 ToolApiException (원문 없이 경로와 상태만)`() {
        server
            .expect()
            .get()
            .withPath("/api/v1/namespaces/$ns/resourcequotas")
            .andReturn(403, mapOf("kind" to "Status", "code" to 403, "message" to "forbidden: secret detail"))
            .always()
        val adapter = RuntimeQuotaAdapter(RuntimeClusters(mapOf("alpha" to ClusterReader(client))))
        val e = shouldThrow<ToolApiException> { adapter.capacity(scope) }
        e.status shouldBe 403
        e.message shouldBe "GET /api/v1/namespaces/$ns/resourcequotas → HTTP 403"
    }
}
