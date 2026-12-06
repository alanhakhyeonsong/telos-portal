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

private val rsScope = DeliveryScope(TenantId("team-a"), AppName("web"), EnvironmentId("alpha"))
private const val RS_NS = "app-team-a-web"

/** 안정 버전 이미지 브리지: 앱 네임스페이스 app-<tenant>-<app> 의 ReplicaSet 이미지를 런타임 조회 클라이언트로 읽는다 (fabric8 목 서버, CRUD) */
@EnableKubernetesMockClient(crud = true)
class RuntimeReplicaSetAdapterTest {
    lateinit var client: KubernetesClient

    @Test
    fun `ReplicaSet 이미지를 읽어 넘기고, RS 나 그 환경 클러스터가 없으면 null`() {
        client
            .apps()
            .replicaSets()
            .inNamespace(RS_NS)
            .resource(
                ReplicaSetBuilder()
                    .withNewMetadata()
                    .withName("web-7bd8f75748")
                    .withNamespace(RS_NS)
                    .endMetadata()
                    .withNewSpec()
                    .withNewTemplate()
                    .withNewSpec()
                    .addNewContainer()
                    .withName("app")
                    .withImage("h/t/web@sha256:old")
                    .endContainer()
                    .endSpec()
                    .endTemplate()
                    .endSpec()
                    .build(),
            ).create()
        val adapter = RuntimeReplicaSetAdapter(RuntimeClusters(mapOf("alpha" to ClusterReader(client))))
        adapter.image(rsScope, "web-7bd8f75748") shouldBe "h/t/web@sha256:old"
        adapter.image(rsScope, "web-nope").shouldBeNull()
        adapter.image(rsScope.copy(environment = EnvironmentId("beta")), "web-7bd8f75748").shouldBeNull()
    }
}

/** 권한 없음은 403 ToolApiException (fabric8 목 서버, 기대 응답) */
@EnableKubernetesMockClient
class RuntimeReplicaSetAdapterForbiddenTest {
    lateinit var server: KubernetesMockServer
    lateinit var client: KubernetesClient

    @Test
    fun `ReplicaSet 조회 권한이 없으면 403 ToolApiException (원문 없이 경로와 상태만)`() {
        val path = "/apis/apps/v1/namespaces/$RS_NS/replicasets/web-7bd8f75748"
        server
            .expect()
            .get()
            .withPath(path)
            .andReturn(403, mapOf("kind" to "Status", "code" to 403, "message" to "forbidden: secret detail"))
            .always()
        val adapter = RuntimeReplicaSetAdapter(RuntimeClusters(mapOf("alpha" to ClusterReader(client))))
        val e = shouldThrow<ToolApiException> { adapter.image(rsScope, "web-7bd8f75748") }
        e.status shouldBe 403
        e.message shouldBe "GET $path → HTTP 403"
    }
}
