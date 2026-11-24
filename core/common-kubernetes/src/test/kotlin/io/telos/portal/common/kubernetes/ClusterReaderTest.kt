package io.telos.portal.common.kubernetes

import io.fabric8.kubernetes.api.model.ContainerStatusBuilder
import io.fabric8.kubernetes.api.model.EventBuilder
import io.fabric8.kubernetes.api.model.PodBuilder
import io.fabric8.kubernetes.api.model.apps.DeploymentBuilder
import io.fabric8.kubernetes.client.KubernetesClient
import io.fabric8.kubernetes.client.server.mock.EnableKubernetesMockClient
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/** 조회 전용 클라이언트 계약 (fabric8 목 서버, CRUD 모드): Pod·Deployment·이벤트 모양과 로그 요청 */
@EnableKubernetesMockClient(crud = true)
class ClusterReaderTest {
    /** 확장이 시험마다 CRUD 목 서버에 붙은 클라이언트를 넣는다 */
    lateinit var client: KubernetesClient
    private lateinit var reader: ClusterReader
    private val ns = "app-team-a-web"

    @BeforeEach
    fun start() {
        client
            .pods()
            .inNamespace(ns)
            .resource(
                PodBuilder()
                    .withNewMetadata()
                    .withName("web-1")
                    .withNamespace(ns)
                    .addNewOwnerReference()
                    .withName("web-abc")
                    .withKind("ReplicaSet")
                    .withApiVersion("apps/v1")
                    .withUid("u")
                    .endOwnerReference()
                    .endMetadata()
                    .withNewSpec()
                    .withNodeName("node-1")
                    .endSpec()
                    .withNewStatus()
                    .withPhase("Running")
                    .withStartTime("2026-11-24T00:00:00Z")
                    .withContainerStatuses(
                        ContainerStatusBuilder()
                            .withName("app")
                            .withImage("harbor/x@sha256:1")
                            .withReady(false)
                            .withRestartCount(3)
                            .withNewState()
                            .withNewWaiting()
                            .withReason("CrashLoopBackOff")
                            .endWaiting()
                            .endState()
                            .build(),
                    ).endStatus()
                    .build(),
            ).create()
        client
            .apps()
            .deployments()
            .inNamespace(ns)
            .resource(
                DeploymentBuilder()
                    .withNewMetadata()
                    .withName(
                        "web",
                    ).withNamespace(ns)
                    .addToAnnotations("deployment.kubernetes.io/revision", "4")
                    .endMetadata()
                    .withNewSpec()
                    .withReplicas(
                        2,
                    ).withNewTemplate()
                    .withNewSpec()
                    .addNewContainer()
                    .withName("app")
                    .withImage("harbor/x@sha256:1")
                    .endContainer()
                    .endSpec()
                    .endTemplate()
                    .endSpec()
                    .withNewStatus()
                    .withReadyReplicas(1)
                    .endStatus()
                    .build(),
            ).create()
        client
            .v1()
            .events()
            .inNamespace(ns)
            .resource(
                EventBuilder()
                    .withNewMetadata()
                    .withName("e1")
                    .withNamespace(ns)
                    .endMetadata()
                    .withType("Warning")
                    .withReason("BackOff")
                    .withMessage("Back-off restarting failed container")
                    .withNewInvolvedObject()
                    .withKind("Pod")
                    .withName("web-1")
                    .endInvolvedObject()
                    .withCount(5)
                    .withLastTimestamp("2026-11-24T00:05:00Z")
                    .build(),
            ).create()
        reader = ClusterReader(client)
    }

    @AfterEach
    fun stop() = reader.close()

    @Test
    fun `Pod 는 준비 여부·재시작·컨테이너 상태 이유를 담는다`() {
        val pod = reader.pods(ns).single()
        pod.name shouldBe "web-1"
        pod.phase shouldBe "Running"
        pod.owner shouldBe "web-abc"
        pod.ready shouldBe false
        pod.restarts shouldBe 3
        pod.containers.single().state shouldBe "waiting"
        pod.containers.single().reason shouldBe "CrashLoopBackOff"
    }

    @Test
    fun `Deployment 는 원하는·준비된 수와 리비전, 이벤트는 이유와 대상을 담는다`() {
        val d = reader.deployments(ns).single()
        d.replicas shouldBe 2
        d.readyReplicas shouldBe 1
        d.revision shouldBe "4"
        d.images shouldBe listOf("harbor/x@sha256:1")
        val e = reader.events(ns).single()
        e.type shouldBe "Warning"
        e.objectName shouldBe "web-1"
        e.count shouldBe 5
    }

    @Test
    fun `없는 Pod 의 로그는 null, 없는 네임스페이스는 빈 목록`() {
        reader.openLog(ns, "nope", null, 10, 1024, false).shouldBeNull()
        reader.pods("app-other").size shouldBe 0
    }
}
