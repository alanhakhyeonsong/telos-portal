package io.telos.portal.provisioner.adapter.common.config

import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.shouldBe
import io.telos.portal.provisioner.adapter.common.config.ProvisionerToolsProperties.CallerAuth
import io.telos.portal.provisioner.adapter.common.config.ProvisionerToolsProperties.Lease
import io.telos.portal.provisioner.adapter.common.config.ProvisionerToolsProperties.Mode
import io.telos.portal.provisioner.adapter.common.config.ProvisionerToolsProperties.OpenBaoJwt
import io.telos.portal.provisioner.adapter.common.config.ProvisionerToolsProperties.Settings
import org.junit.jupiter.api.Test

/**
 * 프로비저너 신원 경로 (계획 provisioner-in-cluster): local(AppRole 래핑 파일·kubeconfig 파일)과 in-cluster(JWT·Pod SA·KV)가 섞이면 기동에서 멈춘다.
 * 실제 프로필 파일 조합은 portal-app ProfileSettingsTest 가 본다
 */
class ProvisionerToolsPropertiesTest {
    private fun local(
        settings: Settings = Settings(caCertFile = "/state/pki/ca.crt"),
        jwt: OpenBaoJwt = OpenBaoJwt(),
        clusterKubeconfigKv: String = "",
        caBundleKv: String = "",
        lease: Lease = Lease(),
    ) = ProvisionerToolsProperties(
        openbaoUrl = "http://127.0.0.1:1",
        wrapFile = "/state/provisioner/openbao-secret-id.wrap",
        kubeconfig = "/state/provisioner/kubeconfig",
        openbaoJwt = jwt,
        clusterKubeconfigKv = clusterKubeconfigKv,
        caBundleKv = caBundleKv,
        harborUrl = "http://127.0.0.1:2",
        keycloakUrl = "http://127.0.0.1:3",
        clusters = mapOf("mgmt" to "telos-local-mgmt"),
        settings = settings,
        lease = lease,
    )

    private fun inCluster() =
        ProvisionerToolsProperties(
            openbaoUrl = "http://openbao.telos-openbao.svc:8200",
            mode = Mode.IN_CLUSTER,
            openbaoJwt = OpenBaoJwt("jwt-telos-mgmt-kr1", "telos-provisioner", "/var/run/secrets/telos/openbao/token"),
            clusterKubeconfigKv = "platform/provisioner/clusters",
            caBundleKv = "platform/provisioner/ca-bundle",
            harborUrl = "http://harbor-core.telos-harbor.svc",
            keycloakUrl = "https://sso.telos-srep.cloud",
            clusters = mapOf("mgmt-kr1" to "telos-nhncloud-mgmt-kr1", "alpha-kr1" to "telos-nhncloud-alpha-kr1"),
            settings = Settings(managementCluster = "mgmt-kr1"),
            lease = Lease(enabled = true, holder = "pod:portal-provisioner-5d8f7"),
            callerAuth = CallerAuth(enabled = true, allowedSubjects = listOf("system:serviceaccount:app-platform-portal-api:portal-api")),
        )

    @Test
    fun `local 과 in-cluster 각각 제 값만 있으면 맞다`() {
        local().identityProblems().shouldBeEmpty()
        local(lease = Lease(enabled = true, holder = "local:alice")).identityProblems().shouldBeEmpty()
        inCluster().identityProblems().shouldBeEmpty()
    }

    @Test
    fun `local 에 클러스터 안 값이 섞이면 사유가 나온다`() {
        local(jwt = OpenBaoJwt(mount = "jwt-telos-mgmt-kr1")).identityProblems() shouldContain "local 에 클러스터 안 값 openbao-jwt 가 섞였다"
        local(clusterKubeconfigKv = "platform/provisioner/clusters").identityProblems().size shouldBe 1
        local(caBundleKv = "platform/provisioner/ca-bundle").identityProblems().size shouldBe 1
        local(settings = Settings()).identityProblems() shouldContain "local 은 settings.ca-cert-file 이 필요하다"
    }

    @Test
    fun `in-cluster 에 로컬 값이 섞이거나 필수 값이 없으면 사유가 나온다`() {
        inCluster().copy(wrapFile = "/state/x.wrap").identityProblems() shouldContain "in-cluster 에 로컬 값 wrap-file 이 섞였다"
        inCluster().copy(kubeconfig = "/state/kubeconfig").identityProblems() shouldContain "in-cluster 에 로컬 값 kubeconfig 가 섞였다"
        inCluster().copy(settings = Settings(caCertFile = "/state/pki/ca.crt")).identityProblems().size shouldBe 1
        inCluster().copy(openbaoJwt = OpenBaoJwt()).identityProblems().size shouldBe 1
        inCluster().copy(lease = Lease()).identityProblems() shouldContain "in-cluster 는 lease.enabled 가 true 여야 한다"
        // 내부 API 를 0.0.0.0 에 열므로 호출자 확인 없이는 기동하지 않는다
        inCluster().copy(callerAuth = CallerAuth()).identityProblems().size shouldBe 1
        inCluster().copy(callerAuth = CallerAuth(enabled = true)).identityProblems().size shouldBe 1
    }

    @Test
    fun `Lease 보유자 이름은 pod 또는 local 접두다`() {
        listOf("alice", "pod:", "node:a", "local:a b", "pod:${"a".repeat(64)}").forEach {
            local(lease = Lease(enabled = true, holder = it)).identityProblems().size shouldBe 1
        }
        local(lease = Lease(enabled = false, holder = "")).identityProblems().shouldBeEmpty()
    }
}
