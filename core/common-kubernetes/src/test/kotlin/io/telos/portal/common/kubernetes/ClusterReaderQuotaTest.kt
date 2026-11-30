package io.telos.portal.common.kubernetes

import io.fabric8.kubernetes.api.model.GenericKubernetesResourceBuilder
import io.fabric8.kubernetes.api.model.Quantity
import io.fabric8.kubernetes.api.model.ResourceQuotaBuilder
import io.fabric8.kubernetes.api.model.apps.DeploymentBuilder
import io.fabric8.kubernetes.client.KubernetesClient
import io.fabric8.kubernetes.client.dsl.base.ResourceDefinitionContext
import io.fabric8.kubernetes.client.server.mock.EnableKubernetesMockClient
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.math.BigDecimal

/** 점진 배포 쿼터 확인용 조회 (fabric8 목 서버, CRUD 모드): ResourceQuota hard·used, Deployment·Rollout 레플리카와 Pod requests */
@EnableKubernetesMockClient(crud = true)
class ClusterReaderQuotaTest {
    lateinit var client: KubernetesClient
    private val ns = "app-team-a-web"

    @Test
    fun `ResourceQuota 의 hard·used 를 수로 읽는다 (cpu 코어, memory 바이트)`() {
        client
            .resourceQuotas()
            .inNamespace(ns)
            .resource(
                ResourceQuotaBuilder()
                    .withNewMetadata()
                    .withName("telos-tenant")
                    .withNamespace(ns)
                    .endMetadata()
                    .withNewStatus()
                    .addToHard("requests.cpu", Quantity("2"))
                    .addToHard("requests.memory", Quantity("3Gi"))
                    .addToHard("pods", Quantity("4"))
                    .addToUsed("requests.cpu", Quantity("500m"))
                    .addToUsed("requests.memory", Quantity("512Mi"))
                    .addToUsed("pods", Quantity("2"))
                    .endStatus()
                    .build(),
            ).create()
        val q = ClusterReader(client).resourceQuotas(ns).single()
        q.hard["requests.cpu"]!!.compareTo(BigDecimal(2)) shouldBe 0
        q.used["requests.cpu"]!!.compareTo(BigDecimal("0.5")) shouldBe 0
        q.used["requests.memory"]!!.compareTo(BigDecimal(512L * 1024 * 1024)) shouldBe 0
        q.hard["pods"]!!.compareTo(BigDecimal(4)) shouldBe 0
        ClusterReader(client).resourceQuotas("other") shouldBe emptyList()
    }

    @Test
    fun `Deployment 의 지금 레플리카와 Pod requests 합을 읽고, 없으면 Rollout, 둘 다 없으면 null`() {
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
                    .addToRequests("cpu", Quantity("250m"))
                    .addToRequests("memory", Quantity("256Mi"))
                    .addToLimits("memory", Quantity("512Mi"))
                    .endResources()
                    .endContainer()
                    .addNewContainer()
                    .withName("side")
                    .withNewResources()
                    .addToRequests("cpu", Quantity("50m"))
                    .addToLimits("memory", Quantity("64Mi"))
                    .endResources()
                    .endContainer()
                    .endSpec()
                    .endTemplate()
                    .endSpec()
                    .withNewStatus()
                    .withReplicas(3)
                    .endStatus()
                    .build(),
            ).create()
        val w = ClusterReader(client).workload(ns, "web")!!
        w.kind shouldBe "Deployment"
        w.replicas shouldBe 3
        w.cpuRequest.compareTo(BigDecimal("0.3")) shouldBe 0
        w.memoryRequest.compareTo(BigDecimal(256L * 1024 * 1024)) shouldBe 0
        // limits 는 컨테이너 합, 없는 키는 0
        w.memoryLimit.compareTo(BigDecimal(576L * 1024 * 1024)) shouldBe 0
        w.cpuLimit.compareTo(BigDecimal.ZERO) shouldBe 0

        client
            .genericKubernetesResources(
                ResourceDefinitionContext
                    .Builder()
                    .withGroup("argoproj.io")
                    .withVersion("v1alpha1")
                    .withKind("Rollout")
                    .withPlural("rollouts")
                    .withNamespaced(true)
                    .build(),
            ).inNamespace(ns)
            .resource(
                GenericKubernetesResourceBuilder()
                    .withApiVersion("argoproj.io/v1alpha1")
                    .withKind("Rollout")
                    .withNewMetadata()
                    .withName("api")
                    .withNamespace(ns)
                    .endMetadata()
                    .addToAdditionalProperties(
                        "spec",
                        mapOf(
                            "replicas" to 2,
                            "template" to
                                mapOf(
                                    "spec" to
                                        mapOf(
                                            "containers" to
                                                listOf(
                                                    mapOf(
                                                        "name" to "app",
                                                        "resources" to mapOf("requests" to mapOf("cpu" to "1", "memory" to "1Gi")),
                                                    ),
                                                ),
                                        ),
                                ),
                        ),
                    ).build(),
            ).create()
        val r = ClusterReader(client).workload(ns, "api")!!
        r.kind shouldBe "Rollout"
        r.replicas shouldBe 2
        r.cpuRequest.compareTo(BigDecimal.ONE) shouldBe 0
        ClusterReader(client).workload(ns, "nope").shouldBeNull()
    }
}
