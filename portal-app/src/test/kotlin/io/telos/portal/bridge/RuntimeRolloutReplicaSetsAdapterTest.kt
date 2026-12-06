package io.telos.portal.bridge

import io.fabric8.kubernetes.api.model.apps.ReplicaSetBuilder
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

private val scope = DeliveryScope(TenantId("team-a"), AppName("web"), EnvironmentId("alpha"))
private const val NS = "app-team-a-web"

/** 전환 전 정리 확인 브리지: Rollout 이 소유한 ReplicaSet 중 안정 버전이 아니고 replicas > 0 인 이름만 (fabric8 목 서버, CRUD) */
@EnableKubernetesMockClient(crud = true)
class RuntimeRolloutReplicaSetsAdapterTest {
    lateinit var client: KubernetesClient

    private fun replicaSet(
        name: String,
        replicas: Int,
        ownerKind: String?,
        ownerName: String,
    ) {
        val meta = ReplicaSetBuilder().withNewMetadata().withName(name).withNamespace(NS)
        if (ownerKind != null) {
            meta
                .addNewOwnerReference()
                .withApiVersion("argoproj.io/v1alpha1")
                .withKind(ownerKind)
                .withName(ownerName)
                .withUid("u-$name")
                .endOwnerReference()
        }
        client
            .apps()
            .replicaSets()
            .inNamespace(NS)
            .resource(
                meta
                    .endMetadata()
                    .withNewSpec()
                    .withReplicas(replicas)
                    .endSpec()
                    .build(),
            ).create()
    }

    @Test
    fun `Rollout 소유 RS 중 안정 RS 가 아니고 replicas 가 0 보다 큰 것만 준다`() {
        replicaSet("web-stable", 3, "Rollout", "web")
        replicaSet("web-aborted", 1, "Rollout", "web")
        replicaSet("web-old", 0, "Rollout", "web")
        replicaSet("other-x", 1, "Rollout", "other")
        replicaSet("web-deploy", 1, "Deployment", "web")
        replicaSet("web-orphan", 1, null, "")
        val adapter = RuntimeRolloutReplicaSetsAdapter(RuntimeClusters(mapOf("alpha" to ClusterReader(client))))
        adapter.remaining(scope, "web", "web-stable") shouldBe listOf("web-aborted")
        adapter.remaining(scope, "web", "web-aborted")!!.sorted() shouldBe listOf("web-stable")
    }

    @Test
    fun `이 환경의 조회 클러스터가 없으면 null`() {
        val adapter = RuntimeRolloutReplicaSetsAdapter(RuntimeClusters(mapOf("alpha" to ClusterReader(client))))
        adapter.remaining(scope.copy(environment = EnvironmentId("beta")), "web", "web-stable").shouldBeNull()
    }
}

/** 목록 권한이 없으면 403 ToolApiException (원문 없이 경로와 상태만) */
@EnableKubernetesMockClient
class RuntimeRolloutReplicaSetsAdapterForbiddenTest {
    lateinit var server: KubernetesMockServer
    lateinit var client: KubernetesClient

    @Test
    fun `ReplicaSet 목록 권한이 없으면 403 ToolApiException`() {
        val path = "/apis/apps/v1/namespaces/$NS/replicasets"
        server
            .expect()
            .get()
            .withPath(path)
            .andReturn(403, mapOf("kind" to "Status", "code" to 403, "message" to "forbidden: secret detail"))
            .always()
        val adapter = RuntimeRolloutReplicaSetsAdapter(RuntimeClusters(mapOf("alpha" to ClusterReader(client))))
        val e = shouldThrow<ToolApiException> { adapter.remaining(scope, "web", "web-stable") }
        e.status shouldBe 403
        e.message shouldBe "GET $path → HTTP 403"
    }
}
