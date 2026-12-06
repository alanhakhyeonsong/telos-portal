package io.telos.portal.common.kubernetes

import io.fabric8.kubernetes.api.model.apps.ReplicaSetBuilder
import io.fabric8.kubernetes.client.KubernetesClient
import io.fabric8.kubernetes.client.server.mock.EnableKubernetesMockClient
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

/** 점진 배포 안정 버전 이미지 조회 (fabric8 목 서버, CRUD 모드): 이름으로 ReplicaSet 하나의 첫 컨테이너 이미지 */
@EnableKubernetesMockClient(crud = true)
class ClusterReaderReplicaSetTest {
    lateinit var client: KubernetesClient
    private val ns = "app-team-a-web"

    private fun replicaSet(
        name: String,
        vararg images: String,
    ) {
        val builder =
            ReplicaSetBuilder()
                .withNewMetadata()
                .withName(name)
                .withNamespace(ns)
                .endMetadata()
                .withNewSpec()
                .withNewTemplate()
                .withNewSpec()
        images.forEachIndexed { i, image ->
            builder
                .addNewContainer()
                .withName("c$i")
                .withImage(image)
                .endContainer()
        }
        client
            .apps()
            .replicaSets()
            .inNamespace(ns)
            .resource(
                builder
                    .endSpec()
                    .endTemplate()
                    .endSpec()
                    .build(),
            ).create()
    }

    @Test
    fun `이름으로 ReplicaSet 의 첫 컨테이너 이미지를 읽는다`() {
        replicaSet("web-7bd8f75748", "h/t/web@sha256:old", "h/t/side:1")
        replicaSet("web-5c6d7e8f9a", "h/t/web@sha256:new")
        ClusterReader(client).replicaSetImage(ns, "web-7bd8f75748") shouldBe "h/t/web@sha256:old"
    }

    @Test
    fun `ReplicaSet 이 없거나 컨테이너가 없으면 null`() {
        replicaSet("web-empty")
        ClusterReader(client).replicaSetImage(ns, "web-nope").shouldBeNull()
        ClusterReader(client).replicaSetImage("other", "web-empty").shouldBeNull()
        ClusterReader(client).replicaSetImage(ns, "web-empty").shouldBeNull()
    }
}
